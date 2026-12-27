package homektv.core

import kotlinx.serialization.Serializable

/** A YouTube video that can be queued. [tag] is a guess from the title: "伴奏", "KTV", "原唱" or "". */
@Serializable
data class Song(
    val videoId: String,
    val title: String,
    val channel: String = "",
    val durationSec: Int = 0,
    val thumbnail: String = "",
    val tag: String = "",
)

@Serializable
enum class ItemStatus { QUEUED, PREPARING, READY, FAILED }

/** One entry in the queue. [by] is the nickname of whoever added it; it is display only. */
@Serializable
data class QueueItem(
    val id: String,
    val song: Song,
    val by: String,
    val status: ItemStatus = ItemStatus.QUEUED,
    val progress: Int = 0,
)

@Serializable
enum class Phase { PREPARING, PLAYING }

@Serializable
data class NowPlaying(
    val item: QueueItem,
    val phase: Phase,
    val paused: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

/**
 * Everything a phone or the TV screen needs to draw. The TV app owns it; clients only ever
 * receive whole snapshots, so [rev] is just a monotonically increasing change counter.
 */
@Serializable
data class AppState(
    val now: NowPlaying? = null,
    val queue: List<QueueItem> = emptyList(),
    val pitch: Int = 0,
    val volume: Int = 100,
    val rev: Long = 0,
)

/** A short message for the TV screen and phones, e.g. "阿雯 点了《后来》". [kind] is "add" or "error". */
@Serializable
data class Notice(val kind: String, val text: String, val by: String = "")

@Serializable
data class HistoryEntry(val song: Song, val by: String, val at: Long)

const val MIN_PITCH = -6
const val MAX_PITCH = 6
