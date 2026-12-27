package homektv.app

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import homektv.core.MediaProvider
import homektv.core.PreparedMedia
import homektv.core.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Downloads songs to the TV's own storage with the bundled yt-dlp and keeps them as a cache.
 *
 * yt-dlp is asked for a video stream plus an audio stream. With no ffmpeg on the device it
 * cannot merge them and leaves two files, "<id>.f<format>.<ext>", which is exactly what the
 * player wants: it plays the pair in sync, so the TV never has to mux anything.
 */
class YtDlpProvider(
    private val context: Context,
    scope: CoroutineScope,
    private val dir: File,
    private val maxBytes: Long = 4L * 1024 * 1024 * 1024,
) : MediaProvider {

    @Volatile private var retained: Set<String> = emptySet()

    /** Unpacking the bundled Python on first launch takes a while, so it starts with the app. */
    private val ready: Deferred<Unit> = scope.async(Dispatchers.IO) {
        dir.mkdirs()
        YoutubeDL.getInstance().init(context)
        updateIfDue()
    }

    override suspend fun prepare(song: Song, onProgress: (Int) -> Unit): PreparedMedia = withContext(Dispatchers.IO) {
        ready.await()
        cached(song.videoId)?.let { files ->
            files.forEach { it.setLastModified(System.currentTimeMillis()) }
            onProgress(100)
            return@withContext files.toMedia(song.videoId)
        }

        partials(song.videoId).forEach { it.delete() }
        val request = YoutubeDLRequest("https://www.youtube.com/watch?v=${song.videoId}").apply {
            addOption("--no-playlist")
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

    private fun filesFor(videoId: String): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith("$videoId.") }?.toList().orEmpty()

    private fun partials(videoId: String) = filesFor(videoId).filter { it.isPartial() }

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

    /** YouTube changes often; a stale yt-dlp is the usual reason downloads start failing. */
    private fun updateIfDue() {
        val prefs = context.getSharedPreferences("ytdlp", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("checked", 0) < UPDATE_INTERVAL_MS) return
        runCatching {
            val status = YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
            Log.i(TAG, "yt-dlp update: $status, version ${YoutubeDL.getInstance().version(context)}")
            prefs.edit().putLong("checked", now).apply()
        }.onFailure { Log.w(TAG, "yt-dlp update failed; keeping the current version", it) }
    }

    companion object {
        private const val TAG = "YtDlpProvider"
        private const val UPDATE_INTERVAL_MS = 24 * 60 * 60 * 1000L

        /** Prefer H.264 up to 1080p (every TV decodes it), then any 1080p video, then a combined file. */
        const val FORMAT = "bv[height<=1080][vcodec^=avc1]+ba[ext=m4a]/bv[height<=1080]+ba/b[height<=1080]/b"
    }
}
