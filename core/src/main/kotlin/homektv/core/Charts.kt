package homektv.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

/** [kind] is "songs" (each entry is a song to search for) or "artists" (each entry is an artist name). */
@Serializable
data class ChartInfo(val id: String, val name: String, val subtitle: String, val kind: String)

/** A chart row names a song, not a video: picking it runs a search, so it cannot go stale. */
@Serializable
data class ChartEntry(val title: String, val artist: String = "")

@Serializable
data class ChartDetail(
    val info: ChartInfo,
    val entries: List<ChartEntry> = emptyList(),
    val updatedAt: Long = 0,
    /** Set instead of [entries] when the chart already knows the exact videos (the household's own history). */
    val songs: List<Song> = emptyList(),
)

/**
 * Song lists that help people pick something to sing.
 *
 * The three "热门" lists are Apple Music's public most-played feeds (listening rank, not
 * karaoke rank). The classics and the two regional artist lists ship with the app and are hand-picked.
 * "家里常唱" comes from this household's own play history.
 */
class Charts(
    private val cacheDir: File,
    private val history: () -> List<HistoryEntry>,
    private val fetch: (String) -> String = ::httpGet,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = 20 * 60 * 60 * 1000L,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val entryList = ListSerializer(ChartEntry.serializer())

    private val apple = mapOf("cn" to "内地热门 50", "tw" to "台湾热门 50", "hk" to "香港热门 50")

    init { cacheDir.mkdirs() }

    fun list(): List<ChartInfo> = buildList {
        apple.forEach { (cc, name) -> add(ChartInfo(cc, name, "Apple Music · 每日更新", "songs")) }
        add(ChartInfo("classics", "经典 50 首", "老歌人人会唱", "songs"))
        add(ChartInfo("artists-hot", "榜上歌手", "三个热门榜里的歌手", "artists"))
        add(ChartInfo("artists-cn", "内地歌手", "按歌手找歌", "artists"))
        add(ChartInfo("artists-hktw", "港台歌手", "按歌手找歌", "artists"))
        add(ChartInfo("home", "家里常唱", "按你家点歌次数", "songs"))
    }

    fun detail(id: String): ChartDetail? {
        val info = list().firstOrNull { it.id == id } ?: return null
        return when (id) {
            in apple.keys -> appleChart(id).let { (entries, at) -> ChartDetail(info, entries, at) }
            "classics" -> ChartDetail(info, bundled("classics.json"))
            "artists-hot" -> ChartDetail(info, chartArtists())
            "artists-cn" -> ChartDetail(info, bundled("artists-cn.json"))
            "artists-hktw" -> ChartDetail(info, bundled("artists-hktw.json"))
            "home" -> ChartDetail(info, songs = history().mostPlayed(50))
            else -> null
        }
    }

    /**
     * Artists appearing in the three live charts, most frequent first. A chart's region says
     * where people listen, not where the artist is from, so this list makes no regional claim;
     * the two regional artist lists are bundled instead.
     */
    private fun chartArtists(): List<ChartEntry> =
        apple.keys.flatMap { appleChart(it).first }
            .flatMap { splitArtists(it.artist) }
            .filter { it.any { ch -> ch.code > 0x2E7F } } // Chinese-named artists; these lists are for Chinese songs
            .groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
            .take(50).map { ChartEntry(it.key) }

    private fun splitArtists(text: String) = text.split(",", "&", "、", " feat. ", " with ").map { it.trim() }.filter { it.isNotEmpty() }

    /** Returns the chart and when it was fetched. Falls back to the last good copy when the fetch fails. */
    private fun appleChart(cc: String): Pair<List<ChartEntry>, Long> {
        val file = File(cacheDir, "apple-$cc.json")
        val fresh = file.exists() && clock() - file.lastModified() < maxAgeMs
        if (!fresh) {
            runCatching {
                val body = fetch("https://rss.marketingtools.apple.com/api/v2/$cc/music/most-played/50/songs.json")
                val entries = json.parseToJsonElement(body).jsonObject.getValue("feed").jsonObject.getValue("results").jsonArray.map {
                    val o = it.jsonObject
                    ChartEntry(o.getValue("name").jsonPrimitive.content, o["artistName"]?.jsonPrimitive?.content.orEmpty())
                }
                if (entries.isNotEmpty()) {
                    file.writeText(json.encodeToString(entryList, entries))
                    file.setLastModified(clock())
                }
            }
        }
        val entries = runCatching { json.decodeFromString(entryList, file.readText()) }.getOrDefault(emptyList())
        return entries to (if (file.exists()) file.lastModified() else 0L)
    }

    private fun bundled(name: String): List<ChartEntry> {
        val text = Charts::class.java.getResourceAsStream("/charts/$name")?.use { it.readBytes().decodeToString() } ?: return emptyList()
        return json.decodeFromString(entryList, text)
    }

    companion object {
        fun httpGet(url: String): String {
            val conn = URI(url).toURL().openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            try {
                if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                return conn.inputStream.use { it.readBytes().decodeToString() }
            } finally {
                conn.disconnect()
            }
        }
    }
}
