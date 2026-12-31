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
    fun `repeat all loops the queue in both directions`() {
        val q = PlayQueue().apply { set(items(3), 2) }
        assertNull(q.takeNextAfterEnd())
        q.repeat = RepeatMode.All
        assertEquals(0, q.nextIndex())
        assertEquals(0, q.takeNextAfterEnd())
        q.jumpTo(0)
        assertEquals(2, q.previousIndex())
        assertEquals(RepeatMode.All, q.repeat)
        q.repeat = RepeatMode.Off
        assertNull(q.previousIndex())
    }

    @Test
    fun `repeat one replays the track a single time`() {
        val q = PlayQueue().apply { set(items(3), 1); repeat = RepeatMode.One }
        // Next and previous leave the track and keep the replay for the one they reach.
        assertEquals(2, q.nextIndex())
        assertEquals(0, q.previousIndex())
        assertEquals(RepeatMode.One, q.repeat)
        assertEquals(1, q.takeNextAfterEnd())
        assertEquals(RepeatMode.Off, q.repeat)
        assertEquals(2, q.takeNextAfterEnd())
    }

    @Test
    fun `repeat modes with a single track`() {
        val q = PlayQueue().apply { set(items(1)); repeat = RepeatMode.All }
        repeat(3) { assertEquals(0, q.takeNextAfterEnd()) }
        q.repeat = RepeatMode.One
        assertEquals(0, q.takeNextAfterEnd())
        assertNull(q.takeNextAfterEnd())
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

    private fun PlayQueue.next(vararg ids: String) = addNext(ids.map { QueueItem("ext", Track(it, it)) })

    @Test
    fun `songs to play next keep the order they were added in`() {
        val q = PlayQueue().apply { set(items(3), 0) }
        q.next("a"); q.next("b", "c"); q.next("d")
        assertEquals(listOf("t1", "a", "b", "c", "d", "t2", "t3"), q.ids())
        // Once some are played, a new one still waits for the others.
        q.jumpTo(2); q.next("e")
        assertEquals(listOf("t1", "a", "b", "c", "d", "e", "t2", "t3"), q.ids())
        // Further on in the queue, it starts again after the current one.
        q.jumpTo(6); q.next("f")
        assertEquals(listOf("t1", "a", "b", "c", "d", "e", "t2", "f", "t3"), q.ids())
    }

    @Test
    fun `songs to play next follow what is moved and saved`() {
        val q = PlayQueue().apply { set(items(3), 0) }
        q.next("a"); q.next("b")
        q.move(3, 2) // t2 between a and b.
        val again = PlayQueue().apply { restore(q.snapshot(0)) }
        again.next("c")
        assertEquals(listOf("t1", "a", "t2", "b", "c", "t3"), again.ids())
        again.move(4, 5) // c to the end.
        again.next("d")
        assertEquals(listOf("t1", "a", "t2", "b", "d", "t3", "c"), again.ids())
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
                6 -> (if (r.nextBoolean()) q.takeNextAfterEnd() else q.nextIndex())?.let { q.jumpTo(it) }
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
