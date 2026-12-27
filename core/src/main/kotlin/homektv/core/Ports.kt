package homektv.core

/** Local files for one song. Video and audio are separate so the TV never has to mux them. */
data class PreparedMedia(val videoId: String, val videoPath: String, val audioPath: String?)

/** Downloaded songs kept on the TV: how many, and their total size in bytes. */
@kotlinx.serialization.Serializable
data class CacheInfo(val songs: Int, val bytes: Long)

/** Gets a song onto local storage. The TV implements this with yt-dlp; tests and the PC dev server fake it. */
interface MediaProvider {
    /** Returns once the song is fully on disk. [onProgress] gets 0..100 and may be called from any thread. */
    suspend fun prepare(song: Song, onProgress: (Int) -> Unit): PreparedMedia

    /** Video ids that are playing or queued; the provider must not evict these from its cache. */
    fun retain(videoIds: Set<String>) {}

    /** The downloaded picture file of a song, or null if it is not on disk. Phones mirror the current song from it. */
    fun videoFile(videoId: String): java.io.File? = null

    /** How much storage the downloaded songs take. */
    suspend fun cacheInfo(): CacheInfo = CacheInfo(0, 0)

    /** Deletes every downloaded song except those playing or queued, and returns what is left. */
    suspend fun clearCache(): CacheInfo = cacheInfo()
}

interface PlayerListener {
    fun onEnded(videoId: String)
    fun onProgress(videoId: String, positionMs: Long, durationMs: Long)
    fun onError(videoId: String, message: String)
}

/** The thing that actually shows video. All methods are called from the engine's single thread. */
interface Player {
    fun setListener(listener: PlayerListener)
    fun play(media: PreparedMedia, pitch: Int, volume: Int)
    fun pause()
    fun resume()
    fun restart()
    /** Jumps to a position in the current song, keeping it playing or paused as it was. */
    fun seek(positionMs: Long)
    fun stop()
    fun setPitch(semitones: Int)
    fun setVolume(percent: Int)
}

interface SongSearch {
    suspend fun search(query: String): List<Song>
    suspend fun suggest(query: String): List<String>
}
