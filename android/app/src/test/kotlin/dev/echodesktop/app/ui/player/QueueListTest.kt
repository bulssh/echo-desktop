package dev.echodesktop.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueListTest {
    private fun moved(items: String, wanted: String, song: Char): String? {
        val (from, to) = changeOf(items.map { "$it" }, wanted.map { "$it" }, "$song") ?: return null
        return items.toMutableList().apply { add(to, removeAt(from)) }.joinToString("")
    }

    @Test
    fun `a song goes where it was dropped`() {
        assertEquals("adbc", moved("abcd", "adbc", 'd'))
        assertEquals("bcda", moved("abcd", "bcda", 'a'))
        assertEquals("dabc", moved("abcd", "dabc", 'd'))
        assertNull(moved("abcd", "abcd", 'b'))
    }

    @Test
    fun `the queue may have changed under the finger`() {
        // b is gone and e is new.
        assertEquals("adce", moved("acde", "abdc", 'd'))
        assertNull(moved("abc", "abdc", 'd'))
    }

    @Test
    fun `the list only moves for a row pushed against an edge`() {
        fun speed(top: Float, from: Float) = edgeSpeed(top, 100, 0, 1_000, from)
        assertEquals(0f, speed(900f, 900f)) // The last row, just taken.
        assertEquals(0f, speed(700f, 900f)) // And moved away from the edge.
        assertEquals(0f, speed(870f, 500f))
        assertEquals(150f, speed(900f, 500f))
        assertEquals(600f, speed(2_000f, 500f))
        assertEquals(-150f, speed(0f, 500f))
    }
}
