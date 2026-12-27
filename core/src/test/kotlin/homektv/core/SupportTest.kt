package homektv.core

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TaggerTest {
    @Test fun `titles are tagged from uploader keywords`() {
        assertEquals("伴奏", Tagger.tag("一路向北 - 周杰伦 KTV伴奏"))
        assertEquals("伴奏", Tagger.tag("Jay Chou - Karaoke Version"))
        assertEquals("KTV", Tagger.tag("后来 刘若英 KTV 字幕"))
        assertEquals("原唱", Tagger.tag("周杰伦 Jay Chou【晴天】Official MV"))
        assertEquals("", Tagger.tag("一路向北 钢琴版"))
    }

    @Test fun `the mode keyword is appended once`() {
        assertEquals("晴天 周杰伦 伴奏", Tagger.buildQuery("  晴天   周杰伦 ", "伴奏"))
        assertEquals("晴天 伴奏", Tagger.buildQuery("晴天 伴奏", "伴奏"))
        assertEquals("晴天 ktv", Tagger.buildQuery("晴天 ktv", "KTV"))
        assertEquals("晴天", Tagger.buildQuery("晴天", ""))
        // English songs get English keywords.
        assertEquals("Shape of You Ed Sheeran karaoke", Tagger.buildQuery("Shape of You Ed Sheeran", "伴奏"))
        assertEquals("Hello Adele karaoke", Tagger.buildQuery("Hello Adele", "KTV"))
        assertEquals("Hello Adele official", Tagger.buildQuery("Hello Adele", "原唱"))
        assertEquals("Hello karaoke", Tagger.buildQuery("Hello karaoke", "伴奏"))
    }
}

class StoreTest {
    private fun tempDir(): File = Files.createTempDirectory("ktv-store").toFile()

    @Test fun `queue and history round trip through files`() {
        val dir = tempDir()
        val store = JsonStore(dir)
        store.saveQueue(listOf(QueueItem("q1", song("a"), "阿雯")))
        store.addHistory(HistoryEntry(song("a"), "阿雯", 1))
        val reopened = JsonStore(dir)
        assertEquals("阿雯", reopened.loadQueue().single().by)
        assertEquals(1, reopened.history().size)
    }

    @Test fun `a corrupt file is treated as empty`() {
        val dir = tempDir()
        File(dir, "queue.json").writeText("{not json")
        assertTrue(JsonStore(dir).loadQueue().isEmpty())
    }

    @Test fun `history is capped and ranked`() {
        val store = JsonStore(tempDir(), historyLimit = 5)
        repeat(4) { store.addHistory(HistoryEntry(song("a"), "x", it.toLong())) }
        repeat(3) { store.addHistory(HistoryEntry(song("b"), "x", 10L + it)) }
        val history = store.history()
        assertEquals(5, history.size)
        assertEquals(song("b").videoId, history.mostPlayed().first().videoId)
        assertEquals(listOf(song("b").videoId, song("a").videoId), history.recent().map { it.videoId })
    }
}

class ChartsTest {
    private val feed = """{"feed":{"results":[{"name":"晴天","artistName":"周杰伦"},{"name":"遇见","artistName":"孙燕姿"},{"name":"NEON","artistName":"A2O"}]}}"""

    @Test fun `apple charts are fetched once and cached`() {
        var calls = 0
        val charts = Charts(Files.createTempDirectory("ktv-charts").toFile(), { emptyList() }, { calls++; feed })
        assertEquals(listOf("晴天", "遇见", "NEON"), charts.detail("cn")!!.entries.map { it.title })
        charts.detail("cn")
        assertEquals(1, calls)
    }

    @Test fun `a failed refresh falls back to the last good copy`() {
        val dir = Files.createTempDirectory("ktv-charts").toFile()
        var now = 0L
        var fail = false
        val charts = Charts(dir, { emptyList() }, { if (fail) error("offline") else feed }, { now }, maxAgeMs = 1000)
        assertEquals(3, charts.detail("tw")!!.entries.size)
        fail = true; now = 10_000_000_000_000
        assertEquals(3, charts.detail("tw")!!.entries.size)
    }

    @Test fun `bundled lists load and unknown ids are null`() {
        val charts = Charts(Files.createTempDirectory("ktv-charts").toFile(), { emptyList() }, { feed })
        assertEquals(50, charts.detail("classics")!!.entries.size)
        assertTrue(charts.detail("artists-cn")!!.entries.size >= 25)
        assertTrue(charts.detail("artists-hktw")!!.entries.size >= 25)
        assertEquals(listOf("周杰伦", "孙燕姿"), charts.detail("artists-hot")!!.entries.map { it.title })
        assertEquals(50, charts.detail("classics-west")!!.entries.size)
        assertTrue(charts.detail("artists-west")!!.entries.size >= 40)
        assertTrue(charts.detail("artists-west")!!.entries.all { it.image.startsWith("https://") })
        assertEquals(3, charts.detail("us")!!.entries.size)
        assertNull(charts.detail("nope"))
    }

    @Test fun `artists from the live charts get a picture, looked up once and only on an exact name`() {
        var lookups = 0
        val charts = Charts(Files.createTempDirectory("ktv-charts").toFile(), { emptyList() }, { url ->
            if ("deezer" !in url) feed
            else {
                lookups++
                // The search answers with related artists too; only the exact name may be used.
                if ("%E5%91%A8%E6%9D%B0%E4%BC%A6" in url) """{"data":[{"name":"别人","picture_medium":"https://img/other.jpg"},{"name":"周杰伦","picture_medium":"https://img/jay.jpg"}]}"""
                else """{"data":[{"name":"别人","picture_medium":"https://img/other.jpg"}]}"""
            }
        })
        val first = charts.detail("artists-hot")!!.entries
        assertEquals(listOf("https://img/jay.jpg", ""), first.map { it.image })
        charts.detail("artists-hot")
        assertEquals(2, lookups)
    }

    @Test fun `the household chart lists exact songs from history`() {
        val history = listOf(HistoryEntry(song("a"), "x", 1), HistoryEntry(song("b"), "x", 2), HistoryEntry(song("b"), "x", 3))
        val charts = Charts(Files.createTempDirectory("ktv-charts").toFile(), { history }, { feed })
        assertEquals(listOf(song("b").videoId, song("a").videoId), charts.detail("home")!!.songs.map { it.videoId })
    }
}
