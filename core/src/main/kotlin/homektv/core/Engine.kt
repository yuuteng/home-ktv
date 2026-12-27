package homektv.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.random.Random

/**
 * The queue and playback state machine. It is the single source of truth: phones and the TV
 * screen only render [state].
 *
 * Every mutation runs on [dispatcher], which must be single-threaded, so none of the fields
 * below need locks. Callbacks from the player and the provider arrive on other threads and are
 * re-posted onto it.
 */
class Engine(
    parent: CoroutineScope,
    private val provider: MediaProvider,
    private val player: Player,
    private val store: Store,
    private val prefetch: Int = 30,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    private val newId: () -> String = { UUID.randomUUID().toString().take(8) },
    private val random: Random = Random.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    /** How many waiting songs download at the same time. More would only split the connection. */
    private val parallelDownloads: Int = 2,
) : PlayerListener {

    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]) + dispatcher)

    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state

    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 16)
    val notices: SharedFlow<Notice> = _notices

    /** Running downloads by video id. */
    private val jobs = HashMap<String, Job>()
    /** Finished downloads for songs that are still current or queued. */
    private val ready = HashMap<String, PreparedMedia>()
    /** Video ids whose last download failed. Cleared when the song reaches the front, so it gets one retry. */
    private val failed = HashSet<String>()

    init {
        player.setListener(this)
        scope.launch {
            val saved = store.loadQueue().map { it.copy(status = ItemStatus.QUEUED, progress = 0) }
            if (saved.isNotEmpty()) update { it.copy(queue = saved) }
            pump()
        }
    }

    // ---- queue ----

    /** Adds a song at the end, or right after the current one when [next] is true ("顶歌"). */
    suspend fun add(song: Song, by: String, next: Boolean = false): QueueItem = onEngine {
        val item = QueueItem(newId(), song, by.ifBlank { "匿名" })
        update { it.copy(queue = if (next) listOf(item) + it.queue else it.queue + item) }
        _notices.tryEmit(Notice("add", "点了《${song.title}》", item.by))
        pump(persist = true)
        item
    }

    suspend fun remove(id: String) = onEngine {
        update { it.copy(queue = it.queue.filterNot { q -> q.id == id }) }
        pump(persist = true)
    }

    /** Moves an item to [toIndex] within the waiting queue; out-of-range indexes are clamped. */
    suspend fun move(id: String, toIndex: Int) = onEngine {
        val queue = _state.value.queue
        val item = queue.firstOrNull { it.id == id } ?: return@onEngine
        val rest = queue - item
        val index = toIndex.coerceIn(0, rest.size)
        update { it.copy(queue = rest.subList(0, index) + item + rest.subList(index, rest.size)) }
        pump(persist = true)
    }

    suspend fun top(id: String) = move(id, 0)

    /** Randomly reorders the waiting songs. The current song is not touched. */
    suspend fun shuffle() = onEngine {
        update { it.copy(queue = it.queue.shuffled(random)) }
        pump(persist = true)
    }

    suspend fun clear() = onEngine {
        update { it.copy(queue = emptyList()) }
        pump(persist = true)
    }

    // ---- playback ----

    suspend fun skip() = onEngine { if (_state.value.now != null) advance() }

    suspend fun pause() = onEngine {
        val now = _state.value.now ?: return@onEngine
        if (now.phase == Phase.PLAYING && !now.paused) {
            player.pause()
            update { it.copy(now = now.copy(paused = true)) }
        }
    }

    suspend fun resume() = onEngine {
        val now = _state.value.now ?: return@onEngine
        if (now.phase == Phase.PLAYING && now.paused) {
            player.resume()
            update { it.copy(now = now.copy(paused = false)) }
        }
    }

    suspend fun restart() = onEngine {
        val now = _state.value.now ?: return@onEngine
        if (now.phase == Phase.PLAYING) {
            player.restart()
            update { it.copy(now = now.copy(paused = false, positionMs = 0)) }
        }
    }

    /** Jumps within the current song. Positions past the end land just before it, so the song still ends normally. */
    suspend fun seek(positionMs: Long) = onEngine {
        val now = _state.value.now ?: return@onEngine
        if (now.phase != Phase.PLAYING || now.durationMs <= 0) return@onEngine
        val target = positionMs.coerceIn(0, (now.durationMs - 1000).coerceAtLeast(0))
        player.seek(target)
        update { it.copy(now = now.copy(positionMs = target)) }
    }

    /** Key shift in semitones, clamped to [MIN_PITCH]..[MAX_PITCH]. It resets to 0 for every new song. */
    suspend fun setPitch(semitones: Int) = onEngine {
        val value = semitones.coerceIn(MIN_PITCH, MAX_PITCH)
        player.setPitch(value)
        update { it.copy(pitch = value) }
    }

    suspend fun setVolume(percent: Int) = onEngine {
        val value = percent.coerceIn(0, 100)
        player.setVolume(value)
        update { it.copy(volume = value) }
    }

    // ---- player callbacks (any thread) ----

    override fun onEnded(videoId: String) {
        scope.launch { if (isPlaying(videoId)) advance() }
    }

    override fun onProgress(videoId: String, positionMs: Long, durationMs: Long) {
        scope.launch {
            val now = _state.value.now ?: return@launch
            if (isPlaying(videoId)) update { it.copy(now = now.copy(positionMs = positionMs, durationMs = durationMs)) }
        }
    }

    override fun onError(videoId: String, message: String) {
        scope.launch {
            val now = _state.value.now ?: return@launch
            if (isPlaying(videoId)) {
                _notices.tryEmit(Notice("error", "《${now.item.song.title}》播放出错，已跳过"))
                advance()
            }
        }
    }

    // ---- internals (engine thread only) ----

    private suspend fun <T> onEngine(block: suspend () -> T): T = withContext(dispatcher) { block() }

    private fun update(change: (AppState) -> AppState) {
        _state.value = change(_state.value).let { it.copy(rev = it.rev + 1) }
    }

    private fun isPlaying(videoId: String): Boolean {
        val now = _state.value.now
        return now != null && now.phase == Phase.PLAYING && now.item.song.videoId == videoId
    }

    private fun advance() {
        player.stop()
        update { it.copy(now = null) }
        pump(persist = true)
    }

    /**
     * Moves things forward after any change: promotes the next song when nothing is current,
     * starts playback once the current song is on disk, and then downloads the waiting songs
     * (the first [prefetch] of them) in the background, [parallelDownloads] at a time.
     */
    private fun pump(persist: Boolean = false) {
        if (_state.value.now == null) {
            val next = _state.value.queue.firstOrNull()
            if (next != null) {
                failed.remove(next.song.videoId)
                player.setPitch(0)
                update {
                    it.copy(
                        now = NowPlaying(next.copy(status = ItemStatus.PREPARING), Phase.PREPARING),
                        queue = it.queue.drop(1),
                        pitch = 0,
                    )
                }
            }
        }

        val now = _state.value.now
        if (now != null && now.phase == Phase.PREPARING) {
            val media = ready[now.item.song.videoId]
            if (media != null) startPlaying(now, media) else ensurePreparing(now.item.song)
        }

        // The song people are waiting for gets the whole connection: the next ones only start
        // downloading once it is playing.
        if (_state.value.now?.phase != Phase.PREPARING) {
            // In queue order, a couple at a time, until every waiting song is on the TV. Whoever
            // is next never has to wait for a download when the song before them ends.
            for (item in _state.value.queue.take(prefetch)) {
                if (jobs.size >= parallelDownloads) break
                if (item.song.videoId !in failed) ensurePreparing(item.song)
            }
        }

        val wanted = wantedIds()
        ready.keys.retainAll(wanted)
        provider.retain(wanted)
        if (persist) store.saveQueue(listOfNotNull(_state.value.now?.item) + _state.value.queue)
    }

    private fun wantedIds(): Set<String> {
        val s = _state.value
        return buildSet {
            s.now?.let { add(it.item.song.videoId) }
            s.queue.forEach { add(it.song.videoId) }
        }
    }

    private fun startPlaying(now: NowPlaying, media: PreparedMedia) {
        val s = _state.value
        player.play(media, s.pitch, s.volume)
        update {
            it.copy(now = now.copy(item = now.item.copy(status = ItemStatus.READY, progress = 100), phase = Phase.PLAYING, paused = false, positionMs = 0))
        }
        store.addHistory(HistoryEntry(now.item.song, now.item.by, clock()))
    }

    private fun ensurePreparing(song: Song) {
        val id = song.videoId
        if (id in ready || id in jobs) return
        setStatus(id, ItemStatus.PREPARING, 0)
        jobs[id] = scope.launch {
            val result = runCatching {
                provider.prepare(song) { percent -> scope.launch { setStatus(id, ItemStatus.PREPARING, percent.coerceIn(0, 100)) } }
            }
            jobs.remove(id)
            result.fold(
                onSuccess = { media ->
                    if (id in wantedIds()) ready[id] = media
                    setStatus(id, ItemStatus.READY, 100)
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    failed += id
                    onPrepareFailed(song)
                },
            )
            pump()
        }
    }

    private fun onPrepareFailed(song: Song) {
        val now = _state.value.now
        if (now != null && now.phase == Phase.PREPARING && now.item.song.videoId == song.videoId) {
            _notices.tryEmit(Notice("error", "《${song.title}》无法播放，已跳过"))
            update { it.copy(now = null) }
            store.saveQueue(_state.value.queue)
        } else {
            setStatus(song.videoId, ItemStatus.FAILED, 0)
        }
    }

    /** Applies a download status to every waiting copy of the song, and to the current one while it is still preparing. */
    private fun setStatus(videoId: String, status: ItemStatus, progress: Int) {
        val s = _state.value
        val now = s.now
        val nowMatches = now != null && now.phase == Phase.PREPARING && now.item.song.videoId == videoId
        val queueMatches = s.queue.any { it.song.videoId == videoId && (it.status != status || it.progress != progress) }
        if (!nowMatches && !queueMatches) return
        update {
            it.copy(
                now = if (nowMatches) now!!.copy(item = now.item.copy(status = if (status == ItemStatus.READY) ItemStatus.READY else ItemStatus.PREPARING, progress = progress)) else it.now,
                queue = it.queue.map { q -> if (q.song.videoId == videoId) q.copy(status = status, progress = progress) else q },
            )
        }
    }
}
