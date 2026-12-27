package homektv.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/** One downloadable stream of a video: where it is and what to call the file. */
data class StreamChoice(val url: String, val itag: Int, val ext: String)

/** The pair of streams the TV plays together. YouTube has no single file with both above 360p. */
data class SongStreams(val video: StreamChoice, val audio: StreamChoice)

/**
 * Finds a song's stream addresses with NewPipeExtractor and downloads them.
 *
 * This is the fast path. yt-dlp can do the same job, but on the TV's slow 32-bit processor its
 * JavaScript step takes over a minute per song (measured: about 70 s); NewPipeExtractor runs in
 * the app's own process and needs one to three seconds. yt-dlp stays as the fallback because it
 * can update itself when YouTube changes and this library cannot.
 */
class NewPipeStreams(private val maxHeight: Int = 1080) {

    init { ensureNewPipe() }

    private val previewLock = Mutex()
    private val hlsUrls = ConcurrentHashMap<String, Pair<Long, String>>()
    private val previews = ConcurrentHashMap<String, Pair<Long, SongStreams>>()

    /** Looks the song up on YouTube. Fails with an exception if it has no usable streams. */
    suspend fun resolve(videoId: String): SongStreams = withContext(Dispatchers.IO) {
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        val audio = pickAudio(info.audioStreams) ?: error("no audio stream for $videoId")
        val video = pickVideo(info.videoOnlyStreams, maxHeight, h264Only = false) ?: error("no video stream for $videoId")
        SongStreams(video, audio)
    }

    /**
     * A small picture stream or the sound stream of a song, for previewing on a phone. The two
     * are separate files, as for the TV. Addresses stay valid for hours, so they are reused
     * while the same person scrubs back and forth.
     */
    suspend fun preview(videoId: String, video: Boolean, fresh: Boolean = false): StreamChoice {
        // The phone asks for picture and sound at the same moment; one lookup must serve both.
        val streams = previewLock.withLock { lookUpPreview(videoId, fresh) }
        return if (video) streams.video else streams.audio
    }

    /**
     * The address of YouTube's own HLS manifest for a song: picture and sound together, in the
     * format phone browsers play natively. Empty when the song has none.
     */
    suspend fun hlsManifest(videoId: String): String {
        hlsUrls[videoId]?.takeIf { System.currentTimeMillis() - it.first < PREVIEW_TTL_MS }?.let { return it.second }
        return previewLock.withLock {
            hlsUrls[videoId]?.takeIf { System.currentTimeMillis() - it.first < PREVIEW_TTL_MS }?.second ?: withContext(Dispatchers.IO) {
                val url = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId").hlsUrl.orEmpty()
                if (hlsUrls.size > 200) hlsUrls.clear()
                hlsUrls[videoId] = System.currentTimeMillis() to url
                url
            }
        }
    }

    private suspend fun lookUpPreview(videoId: String, fresh: Boolean): SongStreams {
        val cached = previews[videoId]?.takeIf { System.currentTimeMillis() - it.first < (if (fresh) FRESH_MS else PREVIEW_TTL_MS) }?.second
        return cached ?: withContext(Dispatchers.IO) {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            val audio = pickAudio(info.audioStreams) ?: error("no audio stream for $videoId")
            val picture = pickVideo(info.videoOnlyStreams, PREVIEW_HEIGHT, h264Only = true) ?: error("no video stream for $videoId")
            if (previews.size > 200) previews.clear()
            SongStreams(picture, audio).also { previews[videoId] = System.currentTimeMillis() to it }
        }
    }

    /**
     * Downloads the song into [dir] as "<id>.f<itag>.<ext>", the same names yt-dlp uses, so the
     * cache does not care which of the two fetched a song. Files appear under their final names
     * only when complete.
     */
    suspend fun download(videoId: String, dir: File, onProgress: (Int) -> Unit) = coroutineScope {
        val first = resolve(videoId)
        val addresses = Addresses(videoId, first)
        val done = AtomicLong()
        val total = AtomicLong()
        val known = java.util.concurrent.atomic.AtomicInteger()
        val report = { _: Long ->
            // Until both sizes are known the percentage would jump backwards, so wait for both.
            val all = total.get()
            if (known.get() == 2 && all > 0) onProgress((done.get() * 100 / all).toInt().coerceIn(0, 99))
        }
        val onSize: (Long) -> Unit = { size -> total.addAndGet(size); known.incrementAndGet() }
        val video = async { fetch(addresses, true, File(dir, "$videoId.f${first.video.itag}.${first.video.ext}"), done, onSize, report) }
        val audio = async { fetch(addresses, false, File(dir, "$videoId.f${first.audio.itag}.${first.audio.ext}"), done, onSize, report) }
        video.await()
        audio.await()
        onProgress(100)
    }

    /**
     * The addresses a download is using. YouTube sometimes starts answering 403 for an address
     * part-way through a file; a new lookup gives addresses that work, and the download carries
     * on from where it was instead of starting over or falling back to yt-dlp.
     */
    private inner class Addresses(private val videoId: String, first: SongStreams) {
        @Volatile private var current = first
        private val lock = Mutex()
        private var lookups = 0

        fun url(video: Boolean) = if (video) current.video.url else current.audio.url

        /** Looks the song up again, unless another piece already did so since [bad] was read. */
        suspend fun replace(bad: String, video: Boolean) = lock.withLock {
            if (url(video) != bad) return@withLock
            if (++lookups > MAX_LOOKUPS) error("still refused after $MAX_LOOKUPS new lookups")
            val fresh = resolve(videoId)
            // A different quality would not continue the same file.
            check(fresh.video.itag == current.video.itag && fresh.audio.itag == current.audio.itag) { "the available streams changed" }
            current = fresh
        }
    }

    /** H.264 first: every TV decodes it in hardware. Then anything else up to the height limit. */
    private fun pickVideo(streams: List<VideoStream>, limit: Int, h264Only: Boolean): StreamChoice? {
        val all = streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.height > 0 }
        val h264 = all.filter { it.codec?.startsWith("avc1") == true }
        // A song that only exists above the limit still gets its smallest version, not nothing.
        fun best(list: List<VideoStream>) = list.filter { it.height <= limit }.maxByOrNull { it.height } ?: list.minByOrNull { it.height }
        val best = best(h264) ?: (if (h264Only) null else best(all)) ?: return null
        return StreamChoice(best.content, best.itag, best.format?.suffix ?: "mp4")
    }

    /** AAC first, for the same reason. A dubbed track is never what a singer wants. */
    private fun pickAudio(streams: List<AudioStream>): StreamChoice? {
        val usable = streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        val original = usable.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }.ifEmpty { usable }
        val best = original.filter { it.codec?.startsWith("mp4a") == true }.maxByOrNull { it.averageBitrate }
            ?: original.maxByOrNull { it.averageBitrate }
            ?: return null
        return StreamChoice(best.content, best.itag, best.format?.suffix ?: "m4a")
    }

    /**
     * YouTube slows a plain whole-file request down to roughly playback speed, but serves ranged
     * requests of a few megabytes at full speed. So the file is fetched in pieces, a few at once.
     */
    private suspend fun fetch(addresses: Addresses, video: Boolean, target: File, done: AtomicLong, onSize: (Long) -> Unit, report: (Long) -> Unit) {
        val part = File(target.path + ".part")
        try {
            withContext(Dispatchers.IO) {
                target.parentFile?.mkdirs()
                RandomAccessFile(part, "rw").use { file ->
                    val size = piece(addresses, video, 0, CHUNK - 1, file, done, report)
                    onSize(size)
                    val gate = Semaphore(PARALLEL)
                    coroutineScope {
                        var from = CHUNK
                        while (from < size) {
                            val start = from
                            launch { gate.withPermit { piece(addresses, video, start, minOf(start + CHUNK, size) - 1, file, done, report) } }
                            from += CHUNK
                        }
                    }
                    check(file.length() == size) { "got ${file.length()} of $size bytes" }
                }
                if (!part.renameTo(target)) error("could not rename ${part.name}")
            }
        } finally {
            part.delete()
        }
    }

    /** Fetches bytes [from]..[to] into [file] and returns the size of the whole stream. */
    private suspend fun piece(addresses: Addresses, video: Boolean, from: Long, to: Long, file: RandomAccessFile, done: AtomicLong, report: (Long) -> Unit): Long {
        var lastError: Exception? = null
        repeat(PIECE_TRIES) { attempt ->
            coroutineContext.ensureActive()
            val url = addresses.url(video)
            var written = 0L
            try {
                Http.get(url, "bytes=$from-$to").use { reply ->
                    if (reply.code != 206) error("HTTP ${reply.code} for bytes $from-$to")
                    val size = reply.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: error("no size in the reply")
                    val buffer = ByteArray(64 * 1024)
                    reply.body!!.byteStream().use { input ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            synchronized(file) {
                                file.seek(from + written)
                                file.write(buffer, 0, n)
                            }
                            written += n
                            report(done.addAndGet(n.toLong()))
                        }
                    }
                    val expected = minOf(to, size - 1) - from + 1
                    if (written != expected) error("got $written of $expected bytes")
                    return size
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                done.addAndGet(-written)
                lastError = e
            }
            // First just ask again; if that also fails, the address itself has gone bad.
            kotlinx.coroutines.delay(300L * (attempt + 1))
            if (attempt >= 1) addresses.replace(url, video)
        }
        throw lastError ?: IllegalStateException("download failed")
    }

    private companion object {
        const val CHUNK = 1L * 1024 * 1024
        const val PARALLEL = 4
        const val PIECE_TRIES = 6
        const val MAX_LOOKUPS = 4
        const val PREVIEW_TTL_MS = 30 * 60 * 1000L
        /** A "fresh" lookup still reuses one made moments ago by the other half of the same preview. */
        const val FRESH_MS = 2_000L
        /** Enough to read the lyrics on a phone, and a tenth of the data of 1080p. */
        const val PREVIEW_HEIGHT = 360
    }
}
