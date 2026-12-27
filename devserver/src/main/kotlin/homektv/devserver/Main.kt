package homektv.devserver

import homektv.core.Charts
import homektv.core.Engine
import homektv.core.JsonStore
import homektv.core.MediaProvider
import homektv.core.NewPipeSearch
import homektv.core.NewPipeStreams
import homektv.core.Player
import homektv.core.PlayerListener
import homektv.core.PreparedMedia
import homektv.core.ServerDeps
import homektv.core.Song
import homektv.core.startServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Runs the real engine, server, search and charts on a PC, with the two TV-only parts faked:
 * "downloading" just waits, and "playing" is a clock. It exists so the phone page can be
 * developed and tested without the TV.
 *
 * Usage: gradlew :devserver:run --args="[port] [songSeconds]"
 * songSeconds > 0 makes every song that long, which is handy for watching songs change.
 */
fun main(args: Array<String>) {
    val port = args.getOrNull(0)?.toIntOrNull() ?: 8080
    val songSeconds = args.getOrNull(1)?.toIntOrNull() ?: 0
    val data = File(".devdata")
    val web = File("web/dist")

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store = JsonStore(data)
    val provider = SimProvider()
    val engine = Engine(scope, provider, SimPlayer(scope, songSeconds), store)
    val charts = Charts(File(data, "charts"), { store.history() })
    val assets = { path: String -> File(web, path).takeIf { it.isFile && it.canonicalPath.startsWith(web.canonicalPath) }?.readBytes() }

    val streams = NewPipeStreams()
    startServer(ServerDeps(engine, NewPipeSearch(), charts, store, assets, streams::preview, streams::hlsManifest, provider), port)
    println("Home KTV dev server: http://localhost:$port  (web files from ${web.absolutePath})")
    Thread.currentThread().join()
}

/** Pretends to download: about three seconds per song, reporting progress. */
private class SimProvider : MediaProvider {
    override suspend fun prepare(song: Song, onProgress: (Int) -> Unit): PreparedMedia {
        for (percent in 0..100 step 10) {
            onProgress(percent)
            delay(300)
        }
        cached += song.videoId
        return PreparedMedia(song.videoId, "sim://${song.videoId}.mp4", "sim://${song.videoId}.m4a")
    }

    private val cached = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    override suspend fun cacheInfo() = homektv.core.CacheInfo(cached.size, cached.size * 30_000_000L)
    override suspend fun clearCache(): homektv.core.CacheInfo { cached.clear(); return cacheInfo() }
}

/** Pretends to play: advances a position once a second and reports the end. */
private class SimPlayer(private val scope: CoroutineScope, private val songSeconds: Int) : Player {
    private lateinit var listener: PlayerListener
    private var ticker: Job? = null
    @Volatile private var paused = false
    @Volatile private var positionMs = 0L

    override fun setListener(listener: PlayerListener) { this.listener = listener }

    override fun play(media: PreparedMedia, pitch: Int, volume: Int) {
        stop()
        paused = false
        positionMs = 0
        val durationMs = (if (songSeconds > 0) songSeconds else 240) * 1000L
        ticker = scope.launch {
            while (isActive && positionMs < durationMs) {
                listener.onProgress(media.videoId, positionMs, durationMs)
                delay(1000)
                if (!paused) positionMs += 1000
            }
            if (isActive) listener.onEnded(media.videoId)
        }
    }

    override fun pause() { paused = true }
    override fun resume() { paused = false }
    override fun restart() { positionMs = 0; paused = false }
    override fun seek(positionMs: Long) { this.positionMs = positionMs }
    override fun stop() { ticker?.cancel(); ticker = null }
    override fun setPitch(semitones: Int) {}
    override fun setVolume(percent: Int) {}
}
