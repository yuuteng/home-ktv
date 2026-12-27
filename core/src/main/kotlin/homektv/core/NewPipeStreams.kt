package homektv.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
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
import java.net.HttpURLConnection
import java.net.URI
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

    private val audioUrls = ConcurrentHashMap<String, Pair<Long, StreamChoice>>()

    /** Looks the song up on YouTube. Fails with an exception if it has no usable streams. */
    suspend fun resolve(videoId: String): SongStreams = withContext(Dispatchers.IO) {
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        val audio = pickAudio(info.audioStreams) ?: error("no audio stream for $videoId")
        audioUrls[videoId] = System.currentTimeMillis() to audio
        val video = pickVideo(info.videoOnlyStreams) ?: error("no video stream for $videoId")
        SongStreams(video, audio)
    }

    /**
     * The address of the song's sound alone, for previewing on a phone. Addresses stay valid for
     * hours, so one is reused while the same person scrubs back and forth.
     */
    suspend fun audio(videoId: String): StreamChoice {
        audioUrls[videoId]?.let { (at, choice) -> if (System.currentTimeMillis() - at < AUDIO_URL_TTL_MS) return choice }
        return withContext(Dispatchers.IO) {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            val audio = pickAudio(info.audioStreams) ?: error("no audio stream for $videoId")
            if (audioUrls.size > 200) audioUrls.clear()
            audioUrls[videoId] = System.currentTimeMillis() to audio
            audio
        }
    }

    /**
     * Downloads the song into [dir] as "<id>.f<itag>.<ext>", the same names yt-dlp uses, so the
     * cache does not care which of the two fetched a song. Files appear under their final names
     * only when complete.
     */
    suspend fun download(videoId: String, dir: File, onProgress: (Int) -> Unit) = coroutineScope {
        val streams = resolve(videoId)
        val done = AtomicLong()
        val total = AtomicLong()
        val known = java.util.concurrent.atomic.AtomicInteger()
        val report = { _: Long ->
            // Until both sizes are known the percentage would jump backwards, so wait for both.
            val all = total.get()
            if (known.get() == 2 && all > 0) onProgress((done.get() * 100 / all).toInt().coerceIn(0, 99))
        }
        val onSize: (Long) -> Unit = { size -> total.addAndGet(size); known.incrementAndGet() }
        val video = async { fetch(streams.video, File(dir, "$videoId.f${streams.video.itag}.${streams.video.ext}"), done, onSize, report) }
        val audio = async { fetch(streams.audio, File(dir, "$videoId.f${streams.audio.itag}.${streams.audio.ext}"), done, onSize, report) }
        video.await()
        audio.await()
        onProgress(100)
    }

    /** H.264 first: every TV decodes it in hardware. Then anything else up to the height limit. */
    private fun pickVideo(streams: List<VideoStream>): StreamChoice? {
        val usable = streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.height in 1..maxHeight }
        val best = usable.filter { it.codec?.startsWith("avc1") == true }.maxByOrNull { it.height }
            ?: usable.maxByOrNull { it.height }
            ?: return null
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
    private suspend fun fetch(stream: StreamChoice, target: File, done: AtomicLong, onSize: (Long) -> Unit, report: (Long) -> Unit) {
        val part = File(target.path + ".part")
        try {
            withContext(Dispatchers.IO) {
                target.parentFile?.mkdirs()
                RandomAccessFile(part, "rw").use { file ->
                    val size = piece(stream.url, 0, CHUNK - 1, file, done, report)
                    onSize(size)
                    val gate = Semaphore(PARALLEL)
                    coroutineScope {
                        var from = CHUNK
                        while (from < size) {
                            val start = from
                            launch { gate.withPermit { piece(stream.url, start, minOf(start + CHUNK, size) - 1, file, done, report) } }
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
    private suspend fun piece(url: String, from: Long, to: Long, file: RandomAccessFile, done: AtomicLong, report: (Long) -> Unit): Long {
        var lastError: Exception? = null
        repeat(3) {
            coroutineContext.ensureActive()
            var written = 0L
            val conn = URI(url).toURL().openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10_000
                conn.readTimeout = 20_000
                conn.setRequestProperty("Range", "bytes=$from-$to")
                val code = conn.responseCode
                if (code != 206) error("HTTP $code for bytes $from-$to")
                val size = conn.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: error("no size in the reply")
                val buffer = ByteArray(64 * 1024)
                conn.inputStream.use { input ->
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
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                done.addAndGet(-written)
                lastError = e
            } finally {
                conn.disconnect()
            }
        }
        throw lastError ?: IllegalStateException("download failed")
    }

    private companion object {
        const val CHUNK = 1L * 1024 * 1024
        const val PARALLEL = 4
        const val AUDIO_URL_TTL_MS = 30 * 60 * 1000L
    }
}
