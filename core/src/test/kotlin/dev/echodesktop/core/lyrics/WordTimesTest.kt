package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WordTimesTest {
    private fun lines(vararg all: Pair<Long, String>) = all.mapIndexed { i, (start, text) ->
        Lyrics.Item(text, start, all.getOrNull(i + 1)?.first ?: (start + 5_000))
    }

    private val song = lines(
        10_000L to "The lantern sways above the door", 12_500L to "And every boat comes home once more",
        15_000L to "I", 16_000L to "Then a short one, slowly", 40_000L to "The tide goes out, the tide comes in", 42_500L to "",
    )

    @Test
    fun `every word has its moment, in order, before the next line`() {
        val words = WordTimes.complete(song, null)!!
        words.forEachIndexed { i, line ->
            assertEquals(song[i].text, line.joinToString("") { it.text })
            line.zipWithNext { a, b -> assertTrue(a.endTime <= b.startTime && a.startTime < b.startTime) }
            if (line.isNotEmpty()) {
                assertEquals(song[i].startTime, line.first().startTime)
                assertTrue(line.last().endTime <= song[i].endTime)
            }
        }
        assertEquals(listOf("The ", "lantern ", "sways ", "above ", "the ", "door"), words[0].map { it.text })
        assertTrue(words.last().isEmpty())
    }

    @Test
    fun `long words take longer, and a line does not drag on over the music that follows`() {
        val words = WordTimes.complete(song, null)!!
        fun length(item: Lyrics.Item) = item.endTime - item.startTime
        assertTrue(length(words[0][1]) > length(words[0][0]))
        assertTrue(words[3].last().endTime < 20_000, "${words[3].last().endTime}")
    }

    @Test
    fun `times given by the source are kept`() {
        val known = listOf(Lyrics.Item("The lantern ", 10_100, 11_000), Lyrics.Item("sways above the door", 11_000, 12_000))
        val words = WordTimes.complete(song, listOf(known))!!
        assertEquals(known, words[0])
        assertEquals(7, words[1].size)
    }

    @Test
    fun `scripts without spaces are lit character by character`() {
        val text = "静かな夜、きょう"
        val words = WordTimes.complete(lines(1_000L to text, 4_000L to "x"), null)!![0]
        assertEquals(text, words.joinToString("") { it.text })
        assertEquals(listOf("静", "か", "な", "夜、", "きょ", "う"), words.map { it.text })
    }

    @Test
    fun `plain lyrics and signs have no words to light`() {
        assertNull(WordTimes.complete(listOf(Lyrics.Item("text", -1, -1)), null))
        assertTrue(WordTimes.complete(lines(0L to "♪", 5_000L to "a"), null)!![0].isEmpty())
    }

    @Test
    fun `a line given in one piece by a source is still estimated word by word`() {
        val lines = listOf(Lyrics.Item("three small words", 1_000, 4_000), Lyrics.Item("Alone", 5_000, 6_000))
        val known = listOf(listOf(lines[0]), listOf(Lyrics.Item("Alone", 5_200, 5_900)))
        val words = WordTimes.complete(lines, known)!!
        assertEquals(3, words[0].size)
        assertEquals(5_200, words[1].single().startTime)
    }
}
