package homektv.core

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Persistence for the queue and play history. */
interface Store {
    fun loadQueue(): List<QueueItem>
    fun saveQueue(items: List<QueueItem>)
    fun addHistory(entry: HistoryEntry)
    fun history(): List<HistoryEntry>
}

class MemoryStore : Store {
    private var queue = emptyList<QueueItem>()
    private val history = mutableListOf<HistoryEntry>()
    override fun loadQueue() = queue
    override fun saveQueue(items: List<QueueItem>) { queue = items }
    @Synchronized override fun addHistory(entry: HistoryEntry) { history += entry }
    @Synchronized override fun history() = history.toList()
}

/**
 * Two small JSON files in [dir]. The data is tiny (a queue and a few thousand history rows at
 * most), so whole-file rewrites are simpler and safer than a database here.
 */
class JsonStore(private val dir: File, private val historyLimit: Int = 5000) : Store {
    private val json = Json { ignoreUnknownKeys = true }
    private val queueFile = File(dir, "queue.json")
    private val historyFile = File(dir, "history.json")
    private var cachedHistory: MutableList<HistoryEntry>? = null

    init { dir.mkdirs() }

    override fun loadQueue(): List<QueueItem> = read(queueFile, ListSerializer(QueueItem.serializer()))

    override fun saveQueue(items: List<QueueItem>) = write(queueFile, json.encodeToString(ListSerializer(QueueItem.serializer()), items))

    @Synchronized
    override fun addHistory(entry: HistoryEntry) {
        val all = loadHistory()
        all += entry
        if (all.size > historyLimit) all.subList(0, all.size - historyLimit).clear()
        write(historyFile, json.encodeToString(ListSerializer(HistoryEntry.serializer()), all))
    }

    @Synchronized
    override fun history(): List<HistoryEntry> = loadHistory().toList()

    private fun loadHistory(): MutableList<HistoryEntry> =
        cachedHistory ?: read(historyFile, ListSerializer(HistoryEntry.serializer())).toMutableList().also { cachedHistory = it }

    private fun <T> read(file: File, serializer: kotlinx.serialization.KSerializer<List<T>>): List<T> =
        // A corrupt or half-written file must not stop the app from starting.
        runCatching { if (file.exists()) json.decodeFromString(serializer, file.readText()) else emptyList() }.getOrDefault(emptyList())

    private fun write(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}

/** Songs played most often, most frequent first. */
fun List<HistoryEntry>.mostPlayed(limit: Int = 50): List<Song> =
    groupBy { it.song.videoId }
        .values
        .sortedWith(compareByDescending<List<HistoryEntry>> { it.size }.thenByDescending { it.maxOf { e -> e.at } })
        .take(limit)
        .map { it.last().song }

/** Distinct songs, most recently played first. */
fun List<HistoryEntry>.recent(limit: Int = 20): List<Song> =
    asReversed().distinctBy { it.song.videoId }.take(limit).map { it.song }
