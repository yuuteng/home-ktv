package homektv.core

import kotlinx.coroutines.CompletableDeferred

fun song(id: String, title: String = "歌$id") = Song(videoId = id.padEnd(11, '0'), title = title, durationSec = 200)

/** Downloads finish at once unless [manual] is set; then each one waits for [finish]. */
class FakeProvider : MediaProvider {
    var manual = false
    val failing = mutableSetOf<String>()
    val calls = mutableListOf<String>()
    var retained = emptySet<String>()
    private val gates = mutableMapOf<String, CompletableDeferred<Unit>>()

    fun finish(song: Song) { gates.getOrPut(song.videoId) { CompletableDeferred() }.complete(Unit) }

    override suspend fun prepare(song: Song, onProgress: (Int) -> Unit): PreparedMedia {
        calls += song.videoId
        if (manual) gates.getOrPut(song.videoId) { CompletableDeferred() }.await()
        gates.remove(song.videoId)
        if (song.videoId in failing) error("download failed")
        return PreparedMedia(song.videoId, "${song.videoId}.mp4", "${song.videoId}.m4a")
    }

    override fun retain(videoIds: Set<String>) { retained = videoIds }
}

class FakePlayer : Player {
    lateinit var listener: PlayerListener
        private set
    val log = mutableListOf<String>()
    var playing: String? = null

    override fun setListener(listener: PlayerListener) { this.listener = listener }
    override fun play(media: PreparedMedia, pitch: Int, volume: Int) { playing = media.videoId; log += "play ${media.videoId} pitch=$pitch" }
    override fun pause() { log += "pause" }
    override fun resume() { log += "resume" }
    override fun restart() { log += "restart" }
    override fun seek(positionMs: Long) { log += "seek $positionMs" }
    override fun stop() { playing = null; log += "stop" }
    override fun setPitch(semitones: Int) { log += "pitch $semitones" }
    override fun setVolume(percent: Int) { log += "volume $percent" }
}

class FakeSearch : SongSearch {
    val queries = mutableListOf<String>()
    override suspend fun search(query: String): List<Song> { queries += query; return listOf(song("s1", "$query 结果")) }
    override suspend fun suggest(query: String) = listOf("$query 伴奏")
}
