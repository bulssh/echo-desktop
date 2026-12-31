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
}
