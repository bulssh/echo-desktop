package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricBreaksTest {
    private val texts = listOf("The lantern sways above the door", "And every boat comes home once more", "The tide goes out, the tide comes in")

    /** Each line ends where the next one starts, as in an .lrc file. */
    private fun lines(vararg starts: Long, texts: List<String> = this.texts) =
        starts.mapIndexed { i, start -> Lyrics.Item(texts[i], start, starts.getOrNull(i + 1) ?: (start + 5_000)) }

    private fun breaks(song: LyricBreaks.Song) = song.lines.filter { LyricBreaks.isBreak(it) }.map { it.startTime to it.endTime }

    @Test
    fun `the line gives way to a note when the voice stops for long`() {
        val texts = texts + texts + texts
        val song = LyricBreaks.mark(lines(1_000, 4_000, 30_000, 33_000, 36_000, 39_000, 42_000, texts = texts), null, 45_000)
        val (from, until) = breaks(song).single()
        assertTrue(from in 7_000..10_000, "$from")
        assertEquals(30_000, until)
        assertEquals(listOf(texts[0], texts[1], LyricBreaks.NOTE, texts[2]), song.lines.take(4).map { it.text })
        // The words stay next to their line.
        assertEquals(song.lines.map { if (LyricBreaks.isBreak(it)) "" else it.text }, song.words!!.map { line -> line.joinToString("") { it.text } })
    }

    @Test
    fun `a breath between two lines changes nothing`() {
        assertEquals(lines(1_000, 4_000, 9_000), LyricBreaks.mark(lines(1_000, 4_000, 9_000), null, 12_000).lines)
    }

    @Test
    fun `the known end of the voice is used rather than a guess`() {
        val lines = lines(1_000, 20_000)
        val held = listOf(listOf(Lyrics.Item(texts[0], 1_000, 13_000)), emptyList())
        assertEquals(listOf(13_400L to 20_000L), breaks(LyricBreaks.mark(lines, held, 23_000)))
        val ended = listOf(lines[0].copy(endTime = 8_000), lines[1])
        assertEquals(listOf(8_400L to 20_000L), breaks(LyricBreaks.mark(ended, null, 23_000)))
    }

    @Test
    fun `a line given too early leaves its place to the music until its first word`() {
        val lines = listOf(Lyrics.Item("one two", 1_000, 3_000), Lyrics.Item("three four", 3_000, 14_000))
        val words = listOf(
            listOf(Lyrics.Item("one ", 1_000, 1_500), Lyrics.Item("two", 1_500, 2_600)),
            listOf(Lyrics.Item("three ", 12_000, 12_500), Lyrics.Item("four", 12_500, 13_000)),
        )
        val song = LyricBreaks.mark(lines, words, 14_000)
        assertEquals(listOf(3_000L to 12_000L), breaks(song))
        assertEquals(12_000L, song.lines.last().startTime)
    }

    @Test
    fun `the start and the end of the song count too`() {
        val found = breaks(LyricBreaks.mark(lines(15_000, 18_000), null, 60_000))
        assertEquals(0L to 15_000L, found.first())
        assertEquals(60_000, found.last().second)
        assertEquals(2, found.size)
        assertEquals(1, breaks(LyricBreaks.mark(lines(15_000, 18_000), null, null)).size, "unknown length: nothing after the last line")
    }

    @Test
    fun `empty lines of the source are kept when they last, and joined`() {
        val texts = listOf("One", "", "Two", "♪", "[Instrumental]", "Three")
        val song = LyricBreaks.mark(lines(0, 2_000, 3_000, 5_000, 9_000, 20_000, texts = texts), null, 22_000)
        assertEquals(listOf("One", "Two", LyricBreaks.NOTE, "Three"), song.lines.map { it.text })
        assertEquals(listOf(5_000L to 20_000L), breaks(song))
    }

    @Test
    fun `no note where a line of an unknown time may be sung`() {
        val lines = lines(1_000, 4_000, 30_000)
        val unknown = Lyrics.Item("Heard badly", -1, -1)
        assertEquals(0, breaks(LyricBreaks.mark(lines.take(2) + unknown + lines.drop(2), null, 33_000)).size)
        // The song goes on and its last lines are not placed yet.
        assertEquals(0, breaks(LyricBreaks.mark(lines.take(2) + unknown, null, 200_000)).size)
    }

    @Test
    fun `lyrics without times stay as they are`() {
        val plain = listOf(Lyrics.Item("One", -1, -1), Lyrics.Item("", -1, -1), Lyrics.Item("Two", -1, -1))
        val song = LyricBreaks.mark(plain, null, 60_000)
        assertEquals(plain, song.lines)
        assertNull(song.words)
    }
}
