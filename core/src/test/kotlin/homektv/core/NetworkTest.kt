package homektv.core

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** These call YouTube and Apple for real. They are skipped unless Gradle runs with -Pnetwork. */
class NetworkTest {
    private val skip = System.getProperty("ktv.skipNetwork") == "true"

    @Test fun `youtube search returns playable songs`() {
        if (skip) return
        val results = runBlocking { NewPipeSearch().search("晴天 周杰伦 伴奏") }
        println("search: ${results.size} results; first = ${results.firstOrNull()}")
        assertTrue(results.size >= 5)
        assertTrue(results.all { it.videoId.length == 11 && it.durationSec > 0 && it.title.isNotBlank() })
    }

    @Test fun `youtube suggestions come back`() {
        if (skip) return
        val list = runBlocking { NewPipeSearch().suggest("周杰伦") }
        println("suggest: $list")
        assertTrue(list.isNotEmpty())
    }

    @Test fun `apple charts return fifty songs per region`() {
        if (skip) return
        val charts = Charts(Files.createTempDirectory("ktv-net").toFile(), { emptyList() })
        for (cc in listOf("cn", "tw", "hk", "us")) {
            val detail = charts.detail(cc)!!
            println("$cc: ${detail.entries.take(3)}")
            assertEquals(50, detail.entries.size)
        }
    }

    @Test fun `a song downloads as a video file and an audio file`() {
        if (skip) return
        val dir = Files.createTempDirectory("ktv-dl").toFile()
        val started = System.currentTimeMillis()
        var last = -1
        runBlocking { NewPipeStreams().download("ukQMwrq19B8", dir, { p -> assertTrue(p >= last, "progress went back from $last to $p"); last = p }) }
        val files = dir.listFiles()!!.sortedByDescending { it.length() }
        println("download: ${System.currentTimeMillis() - started} ms, ${files.map { it.name + " " + it.length() }}")
        assertEquals(2, files.size)
        assertTrue(files.none { it.name.endsWith(".part") })
        assertTrue(files[0].length() > 5_000_000 && files[1].length() > 1_000_000)
        assertEquals(100, last)
        dir.deleteRecursively()
    }
}
