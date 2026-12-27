package homektv.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class EngineTest {
    private val provider = FakeProvider()
    private val player = FakePlayer()
    private val store = MemoryStore()
    private val a = song("a"); private val b = song("b"); private val c = song("c"); private val d = song("d")

    // The engine's own coroutines live in backgroundScope, which advanceUntilIdle() does not
    // drive. Nothing here uses delays, so runCurrent() runs everything that is pending.
    private fun TestScope.engine(prefetch: Int = 2): Engine {
        var n = 0
        return Engine(backgroundScope, provider, player, store, prefetch, StandardTestDispatcher(testScheduler), { "q${++n}" }, Random(7), { 1000L })
    }

    private fun Engine.queueIds() = state.value.queue.map { it.song.videoId }

    @Test fun `first song starts playing and is recorded in history`() = runTest {
        val e = engine()
        e.add(a, "阿雯"); runCurrent()
        val now = assertNotNull(e.state.value.now)
        assertEquals(Phase.PLAYING, now.phase)
        assertEquals(a.videoId, player.playing)
        assertEquals("阿雯", now.item.by)
        assertEquals(listOf(a.videoId), store.history().map { it.song.videoId })
    }

    @Test fun `songs queue in arrival order and next jumps the line`() = runTest {
        val e = engine()
        e.add(a, "x"); e.add(b, "x"); e.add(c, "x"); runCurrent()
        e.add(d, "x", next = true); runCurrent()
        assertEquals(a.videoId, e.state.value.now?.item?.song?.videoId)
        assertEquals(listOf(d, b, c).map { it.videoId }, e.queueIds())
    }

    @Test fun `top move and remove reorder the waiting songs`() = runTest {
        val e = engine()
        listOf(a, b, c, d).forEach { e.add(it, "x") }; runCurrent()
        val items = e.state.value.queue
        e.top(items[2].id); runCurrent()
        assertEquals(listOf(d, b, c).map { it.videoId }, e.queueIds())
        e.move(items[2].id, 99); runCurrent()
        assertEquals(listOf(b, c, d).map { it.videoId }, e.queueIds())
        e.remove(items[1].id); runCurrent()
        assertEquals(listOf(b, d).map { it.videoId }, e.queueIds())
        e.clear(); runCurrent()
        assertTrue(e.queueIds().isEmpty())
        assertEquals(a.videoId, player.playing)
    }

    @Test fun `shuffle keeps the same songs and leaves the current one alone`() = runTest {
        val e = engine()
        val songs = (1..8).map { song("s$it") }
        e.add(a, "x"); songs.forEach { e.add(it, "x") }; runCurrent()
        val before = e.queueIds()
        e.shuffle(); runCurrent()
        assertEquals(before.toSet(), e.queueIds().toSet())
        assertTrue(before != e.queueIds())
        assertEquals(a.videoId, e.state.value.now?.item?.song?.videoId)
    }

    @Test fun `when a song ends the next one starts and the key resets`() = runTest {
        val e = engine()
        e.add(a, "x"); e.add(b, "x"); runCurrent()
        e.setPitch(3); runCurrent()
        assertEquals(3, e.state.value.pitch)
        player.listener.onEnded(a.videoId); runCurrent()
        assertEquals(b.videoId, player.playing)
        assertEquals(0, e.state.value.pitch)
        player.listener.onEnded(b.videoId); runCurrent()
        assertNull(e.state.value.now)
        assertNull(player.playing)
    }

    @Test fun `an end event for a song that is no longer current is ignored`() = runTest {
        val e = engine()
        e.add(a, "x"); e.add(b, "x"); runCurrent()
        e.skip(); runCurrent()
        player.listener.onEnded(a.videoId); runCurrent()
        assertEquals(b.videoId, player.playing)
    }

    @Test fun `the current song downloads alone, then the whole queue two at a time`() = runTest {
        provider.manual = true
        val e = engine(prefetch = 30)
        listOf(a, b, c, d).forEach { e.add(it, "x") }; runCurrent()
        assertEquals(listOf(a.videoId), provider.calls)
        assertEquals(Phase.PREPARING, e.state.value.now?.phase)
        provider.finish(a); runCurrent()
        assertEquals(Phase.PLAYING, e.state.value.now?.phase)
        assertEquals(setOf(a, b, c).map { it.videoId }.toSet(), provider.calls.toSet())
        assertEquals(ItemStatus.PREPARING, e.state.value.queue[0].status)
        assertEquals(ItemStatus.QUEUED, e.state.value.queue[2].status)
        assertEquals(setOf(a, b, c, d).map { it.videoId }.toSet(), provider.retained)
        // When one finishes, the next waiting song starts, until all of them are on disk.
        provider.finish(b); runCurrent()
        assertEquals(setOf(a, b, c, d).map { it.videoId }.toSet(), provider.calls.toSet())
        provider.finish(c); provider.finish(d); runCurrent()
        assertTrue(e.state.value.queue.all { it.status == ItemStatus.READY })
    }

    @Test fun `a song that cannot be downloaded is skipped with a notice`() = runTest {
        provider.failing += a.videoId
        val e = engine()
        val notices = mutableListOf<Notice>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { e.notices.toList(notices) }
        runCurrent()
        e.add(a, "x"); e.add(b, "x"); runCurrent()
        assertEquals(b.videoId, player.playing)
        assertTrue(notices.any { it.kind == "error" })
    }

    @Test fun `a failed queued song is marked and retried once it reaches the front`() = runTest {
        val e = engine()
        e.add(a, "x"); runCurrent()
        provider.failing += b.videoId
        e.add(b, "x"); runCurrent()
        assertEquals(ItemStatus.FAILED, e.state.value.queue.single().status)
        provider.failing.clear()
        e.skip(); runCurrent()
        assertEquals(b.videoId, player.playing)
        assertEquals(2, provider.calls.count { it == b.videoId })
    }

    @Test fun `pause resume restart and clamped key and volume`() = runTest {
        val e = engine()
        e.add(a, "x"); runCurrent()
        e.pause(); runCurrent()
        assertEquals(true, e.state.value.now?.paused)
        e.pause(); e.resume(); runCurrent()
        assertEquals(false, e.state.value.now?.paused)
        player.listener.onProgress(a.videoId, 5000, 200_000); runCurrent()
        assertEquals(5000, e.state.value.now?.positionMs)
        e.restart(); runCurrent()
        assertEquals(0, e.state.value.now?.positionMs)
        e.setPitch(99); e.setVolume(-5); runCurrent()
        assertEquals(MAX_PITCH, e.state.value.pitch)
        assertEquals(0, e.state.value.volume)
        assertEquals(1, player.log.count { it == "pause" })
    }

    @Test fun `seeking moves within the song and never past its end`() = runTest {
        val e = engine()
        e.add(a, "x"); runCurrent()
        player.listener.onProgress(a.videoId, 1_000, 200_000); runCurrent()
        e.seek(90_000); runCurrent()
        assertEquals(90_000, e.state.value.now?.positionMs)
        e.seek(999_000); runCurrent()
        assertEquals(199_000, e.state.value.now?.positionMs)
        assertTrue(player.log.containsAll(listOf("seek 90000", "seek 199000")))
    }

    @Test fun `the queue survives a restart`() = runTest {
        val e1 = engine()
        e1.add(a, "阿雯"); e1.add(b, "老王"); runCurrent()
        val restored = Engine(backgroundScope, FakeProvider(), FakePlayer(), store, 2, StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals(a.videoId, restored.state.value.now?.item?.song?.videoId)
        assertEquals(listOf(b.videoId), restored.state.value.queue.map { it.song.videoId })
        assertEquals("老王", restored.state.value.queue.single().by)
    }

    @Test fun `skipping while a song is still downloading moves on`() = runTest {
        provider.manual = true
        val e = engine()
        e.add(a, "x"); e.add(b, "x"); runCurrent()
        e.skip(); runCurrent()
        assertEquals(b.videoId, e.state.value.now?.item?.song?.videoId)
        provider.finish(b); runCurrent()
        assertEquals(b.videoId, player.playing)
    }
}
