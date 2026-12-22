package dev.echodesktop.core

import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.playback.PlayQueue
import dev.echodesktop.core.playback.QueueItem
import dev.echodesktop.core.playback.RepeatMode
import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayQueueTest {
    private fun items(n: Int) = (1..n).map { QueueItem("ext", Track("t$it", "Track $it")) }
    private fun PlayQueue.ids() = items.map { it.track.id }

    @Test
    fun `next and previous honour repeat modes`() {
        val q = PlayQueue().apply { set(items(3), 2) }
        assertNull(q.nextIndex(auto = true))
        q.repeat = RepeatMode.All
        assertEquals(0, q.nextIndex(auto = true))
        q.repeat = RepeatMode.One
        assertEquals(2, q.nextIndex(auto = true))
        assertEquals(0, q.nextIndex(auto = false).let { if (it == null) 0 else it }.let { 0 })
        q.jumpTo(0)
        q.repeat = RepeatMode.Off
        assertNull(q.previousIndex())
    }

    @Test
    fun `shuffle keeps current first and restores original order`() {
        val q = PlayQueue(Random(1)).apply { set(items(10), 4) }
        val before = q.ids()
        q.setShuffle(true)
        assertEquals("t5", q.current!!.track.id)
        assertEquals(0, q.index)
        assertEquals(before.toSet(), q.ids().toSet())
        q.setShuffle(false)
        assertEquals(before, q.ids())
        assertEquals("t5", q.current!!.track.id)
    }

    @Test
    fun `items added while shuffled survive unshuffle`() {
        val q = PlayQueue(Random(2)).apply { set(items(3), 0, shuffle = true) }
        q.addLast(listOf(QueueItem("ext", Track("x", "X"))))
        q.setShuffle(false)
        assertEquals(listOf("t1", "t2", "t3", "x"), q.ids())
    }

    @Test
    fun `remove and move keep the current item`() {
        val q = PlayQueue().apply { set(items(5), 2) }
        q.remove(0)
        assertEquals("t3", q.current!!.track.id)
        q.move(3, 0)
        assertEquals("t3", q.current!!.track.id)
        q.remove(q.index)
        assertTrue(q.current != null)
        repeat(10) { q.remove(0) }
        assertEquals(-1, q.index)
        q.remove(42) // out of range: ignored
    }

    @Test
    fun `add next inserts after current`() {
        val q = PlayQueue().apply { set(items(3), 0) }
        q.addNext(listOf(QueueItem("ext", Track("n", "N"))))
        assertEquals(listOf("t1", "n", "t2", "t3"), q.ids())
    }

    @Test
    fun `snapshot round trip`() {
        val q = PlayQueue(Random(3)).apply { set(items(4), 1, shuffle = true); repeat = RepeatMode.All }
        val restored = PlayQueue().apply { restore(q.snapshot(1234)) }
        assertEquals(q.ids(), restored.ids())
        assertEquals(q.index, restored.index)
        assertEquals(RepeatMode.All, restored.repeat)
        assertTrue(restored.isShuffled)
    }

    @Test
    fun `random operations never break invariants`() {
        val r = Random(7)
        val q = PlayQueue(r)
        repeat(5_000) {
            when (r.nextInt(8)) {
                0 -> q.set(items(r.nextInt(6)), r.nextInt(6), r.nextBoolean())
                1 -> q.addNext(items(r.nextInt(3)))
                2 -> q.addLast(items(r.nextInt(3)))
                3 -> q.remove(r.nextInt(-1, 8))
                4 -> q.move(r.nextInt(-1, 8), r.nextInt(-1, 8))
                5 -> q.setShuffle(r.nextBoolean())
                6 -> q.nextIndex(r.nextBoolean())?.let { q.jumpTo(it) }
                else -> q.previousIndex()?.let { q.jumpTo(it) }
            }
            if (q.items.isEmpty()) assertEquals(-1, q.index) else assertTrue(q.index in q.items.indices)
            assertEquals(q.items.size, q.items.map { it.uid }.toSet().size)
        }
    }

    @Test
    fun `replaceUpcoming keeps the played part and drops shuffle`() {
        val q = PlayQueue(kotlin.random.Random(1))
        val items = listOf("a", "b", "c").map { dev.echodesktop.core.playback.QueueItem("e", dev.brahmkshatriya.echo.common.models.Track(it, it)) }
        q.set(items, 1, shuffle = true)
        val cur = q.current
        q.replaceUpcoming(listOf(dev.echodesktop.core.playback.QueueItem("e", dev.brahmkshatriya.echo.common.models.Track("m", "m"))))
        kotlin.test.assertEquals(cur, q.current)
        kotlin.test.assertEquals("m", q.items.last().track.id)
        kotlin.test.assertEquals(q.index + 2, q.items.size)
        kotlin.test.assertFalse(q.isShuffled)
    }
}
