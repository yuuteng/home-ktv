package homektv.app

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import homektv.core.CacheInfo
import homektv.core.MediaProvider
import homektv.core.NewPipeStreams
import homektv.core.PreparedMedia
import homektv.core.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Downloads songs to the TV's own storage and keeps them as a cache.
 *
 * A song is first fetched through [fast] (NewPipeExtractor), which takes seconds. Only when
 * that fails does the bundled yt-dlp run: it is far slower on this TV, over a minute per song,
 * but it updates itself and so keeps working after YouTube changes something.
 *
 * yt-dlp is asked for a video stream plus an audio stream. With no ffmpeg on the device it
 * cannot merge them and leaves two files, "<id>.f<format>.<ext>", which is exactly what the
 * player wants: it plays the pair in sync, so the TV never has to mux anything.
 */
class YtDlpProvider(
    private val context: Context,
    scope: CoroutineScope,
    private val dir: File,
    private val fast: NewPipeStreams,
    private val maxBytes: Long = 4L * 1024 * 1024 * 1024,
) : MediaProvider {

    @Volatile private var retained: Set<String> = emptySet()

    /** Unpacking the bundled Python on first launch takes a while, so it starts with the app. */
    private val ready: Deferred<Unit> = scope.async(Dispatchers.IO) {
        dir.mkdirs()
        discardCorruptRuntime()
        YoutubeDL.getInstance().init(context)
        update(force = false)
    }

    override suspend fun prepare(song: Song, onProgress: (Int) -> Unit): PreparedMedia =
        try {
            try {
                download(song, onProgress)
            } catch (e: YoutubeDLException) {
                // The yt-dlp inside the APK is too old for today's YouTube; only an updated copy
                // works. If a download fails and a newer yt-dlp can be fetched, try once more.
                if (!withContext(Dispatchers.IO) { update(force = true) }) throw e
                Log.w(TAG, "retrying ${song.videoId} with the updated yt-dlp")
                download(song, onProgress)
            }
        } catch (e: Exception) {
            // The engine only tells the singers that the song was skipped; the reason goes here.
            if (e !is kotlinx.coroutines.CancellationException) Log.e(TAG, "could not prepare ${song.videoId} (${song.title})", e)
            throw e
        }

    private suspend fun download(song: Song, onProgress: (Int) -> Unit): PreparedMedia = withContext(Dispatchers.IO) {
        cached(song.videoId)?.let { files ->
            files.forEach { it.setLastModified(System.currentTimeMillis()) }
            onProgress(100)
            return@withContext files.toMedia(song.videoId)
        }

        filesFor(song.videoId).forEach { it.delete() }
        try {
            val started = System.currentTimeMillis()
            fast.download(song.videoId, dir, onProgress)
            val files = cached(song.videoId) ?: error("no file after the download")
            Log.i(TAG, "fetched ${song.videoId} in ${System.currentTimeMillis() - started} ms: ${files.joinToString { "${it.name} ${it.length() / 1024} KB" }}")
            evict()
            return@withContext files.toMedia(song.videoId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "fast download of ${song.videoId} failed; falling back to yt-dlp", e)
            filesFor(song.videoId).forEach { it.delete() }
        }

        ready.await()
        val request = YoutubeDLRequest("https://www.youtube.com/watch?v=${song.videoId}").apply {
            addOption("--no-playlist")
            // Same reason as the app's own HTTP client: one IP family for the lookup and the download.
            addOption("--force-ipv4")
            addOption("--no-mtime")
            addOption("-f", FORMAT)
            addOption("-o", File(dir, "%(id)s.%(ext)s").absolutePath)
        }

        // Progress restarts from zero for the second file; the video is by far the larger one.
        var fileIndex = 0
        var last = 0f
        YoutubeDL.getInstance().execute(request, "dl-${song.videoId}") { percent, _, _ ->
            if (percent + 30 < last) fileIndex++
            last = percent
            val overall = if (fileIndex == 0) percent * 0.85f else 85 + percent * 0.15f
            onProgress(overall.toInt().coerceIn(0, 99))
        }

        val files = cached(song.videoId) ?: error("yt-dlp finished but left no file for ${song.videoId}")
        evict()
        onProgress(100)
        files.toMedia(song.videoId)
    }

    override fun retain(videoIds: Set<String>) { retained = videoIds }

    override fun videoFile(videoId: String): File? = cached(videoId)?.firstOrNull()

    override suspend fun cacheInfo(): CacheInfo = withContext(Dispatchers.IO) {
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        CacheInfo(files.map { it.name.substringBefore('.') }.distinct().size, files.sumOf { it.length() })
    }

    override suspend fun clearCache(): CacheInfo = withContext(Dispatchers.IO) {
        // Songs that are playing or waiting stay: deleting them would stop the party.
        dir.listFiles()?.filter { it.isFile && it.name.substringBefore('.') !in retained }?.forEach { it.delete() }
        Log.i(TAG, "song cache cleared by a singer")
        cacheInfo()
    }

    private fun filesFor(videoId: String): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith("$videoId.") }?.toList().orEmpty()

    /** The finished files for a song, or null if it is not fully downloaded. */
    private fun cached(videoId: String): List<File>? {
        val files = filesFor(videoId)
        if (files.isEmpty() || files.any { it.isPartial() }) return null
        return files.sortedByDescending { it.length() }
    }

    private fun File.isPartial() = name.endsWith(".part") || name.endsWith(".ytdl")

    /** The larger file is the video. A lone file already contains both video and sound. */
    private fun List<File>.toMedia(videoId: String) =
        PreparedMedia(videoId, this[0].absolutePath, getOrNull(1)?.absolutePath)

    /** Deletes the least recently used songs until the cache fits, never touching queued ones. */
    private fun evict() {
        val bySong = dir.listFiles()?.filter { it.isFile }?.groupBy { it.name.substringBefore('.') }.orEmpty()
        var total = bySong.values.sumOf { files -> files.sumOf { it.length() } }
        if (total <= maxBytes) return
        val oldestFirst = bySong.entries.filter { it.key !in retained }.sortedBy { e -> e.value.maxOf { it.lastModified() } }
        for ((id, files) in oldestFirst) {
            if (total <= maxBytes) break
            total -= files.sumOf { it.length() }
            files.forEach { it.delete() }
            Log.i(TAG, "evicted $id from the song cache")
        }
    }

    /**
     * If the TV loses power while the bundled Python is being unpacked or updated, files can be
     * left empty. Python then fails to start ("CANNOT LINK EXECUTABLE ... file size: 0") and the
     * library never notices, because it only unpacks when its folder is missing. So an empty
     * file anywhere in that folder means: delete it all and let init() unpack a fresh copy.
     */
    private fun discardCorruptRuntime() {
        val runtime = File(context.noBackupFilesDir, "youtubedl-android")
        if (!runtime.exists()) return
        val broken = runtime.walkTopDown().firstOrNull { it.isFile && it.length() == 0L && (it.extension == "so" || it.name == "yt-dlp") }
        if (broken != null) {
            Log.w(TAG, "yt-dlp runtime is damaged (${broken.name} is empty); unpacking it again")
            runtime.deleteRecursively()
            // The library remembers which yt-dlp version it last downloaded. Without clearing
            // that, it would unpack the old bundled copy and still report "already up to date".
            context.getSharedPreferences(LIBRARY_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
            context.getSharedPreferences("ytdlp", Context.MODE_PRIVATE).edit().remove("checked").apply()
        }
    }

    /**
     * Fetches the newest yt-dlp: once a day, or right away when [force] is set. YouTube changes
     * often, so a stale yt-dlp is the usual reason downloads start failing. Returns true only
     * when a newer version was actually installed.
     */
    @Synchronized
    private fun update(force: Boolean): Boolean {
        val prefs = context.getSharedPreferences("ytdlp", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("checked", 0) < UPDATE_INTERVAL_MS) return false
        if (force) {
            // A forced refresh downloads yt-dlp again even if the library believes it is current:
            // its record and the file on disk can disagree. Not more than once an hour, so that
            // one video that simply cannot be downloaded does not re-fetch yt-dlp every time.
            if (now - prefs.getLong("forced", 0) < FORCE_INTERVAL_MS) return false
            prefs.edit().putLong("forced", now).apply()
            context.getSharedPreferences(LIBRARY_PREFS, Context.MODE_PRIVATE).edit().remove("dlpVersion").remove("dlpVersionName").apply()
        }
        return runCatching {
            val status = YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
            Log.i(TAG, "yt-dlp update: $status, version ${YoutubeDL.getInstance().version(context)}")
            prefs.edit().putLong("checked", now).apply()
            status == YoutubeDL.UpdateStatus.DONE
        }.onFailure { Log.w(TAG, "yt-dlp update failed; keeping the current version", it) }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "YtDlpProvider"
        /** The youtubedl-android library's own preferences file. */
        private const val LIBRARY_PREFS = "youtubedl-android"
        private const val UPDATE_INTERVAL_MS = 24 * 60 * 60 * 1000L
        private const val FORCE_INTERVAL_MS = 60 * 60 * 1000L

        /** Prefer H.264 up to 1080p (every TV decodes it), then any 1080p video, then a combined file. */
        const val FORMAT = "bv[height<=1080][vcodec^=avc1]+ba[ext=m4a]/bv[height<=1080]+ba/b[height<=1080]/b"
    }
}
