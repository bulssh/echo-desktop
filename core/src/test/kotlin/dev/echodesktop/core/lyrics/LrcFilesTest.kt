package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LrcFilesTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `synced lyrics survive a save and a read`() {
        val audio = File(dir, "01 - Song.flac").apply { writeText("x") }
        val lines = listOf(Lyrics.Item("Hello", 1_230, 4_000), Lyrics.Item("", 4_000, 5_000), Lyrics.Item("Wörld ✨", 65_500, 70_000))
        val file = LrcFiles.write(audio, lines)
        assertEquals("01 - Song.lrc", file.name)
        val read = LrcFiles.read(audio)!!
        assertEquals(listOf("Hello", "", "Wörld ✨"), read.map { it.text })
        assertEquals(listOf(1_230L, 4_000L, 65_500L), read.map { it.startTime })
    }

    @Test
    fun `plain lyrics stay plain`() {
        val audio = File(dir, "a.mp3")
        LrcFiles.write(audio, listOf(Lyrics.Item("one", -1, -1), Lyrics.Item("two", -1, -1)))
        val read = LrcFiles.read(audio)!!
        assertEquals(listOf("one", "two"), read.map { it.text })
        assertTrue(read.all { it.startTime < 0 })
    }

    @Test
    fun `standard lrc with metadata and repeated tags is understood`() {
        val lines = LrcFiles.parse("[ar:Artist]\n[ti:Title]\n[00:10.5]a\n[00:05.00][00:20.00]chorus\r\n")
        assertEquals(listOf("chorus" to 5_000L, "a" to 10_500L, "chorus" to 20_000L), lines.map { it.text to it.startTime })
        assertEquals(10_500L, lines[0].endTime)
    }

    @Test
    fun `the times of the words survive a save, and other players see plain lines`() {
        val audio = File(dir, "words.flac")
        fun word(text: String, start: Long, end: Long) = Lyrics.Item(text, start, end)
        val sung = Lyrics.WordByWord(
            listOf(
                listOf(word(" Hello ", 1_234, 1_500), word("bright ", 1_500, 1_900), word("world", 1_950, 2_600)),
                emptyList(),
                listOf(word("again", 5_000, 5_700)),
            ),
        )
        LrcFiles.write(audio, sung.toLines(), sung.toWords())
        assertEquals(2, LrcFiles.read(audio)!!.size)
        val found = LrcFiles.load(audio, "saved")!!
        assertEquals("saved", found.source)
        assertEquals(listOf("Hello ", "bright ", "world"), found.words!![0].map { it.text })
        assertEquals(listOf(1_234L, 1_500L, 1_950L), found.words[0].map { it.startTime })
        assertEquals(5_700L, found.words[1].single().endTime)
    }

    @Test
    fun `words are forgotten once the line was edited or belongs to another version`() {
        val lines = listOf(Lyrics.Item("a longer text than before", 1_000, 2_000))
        assertNull(LrcFiles.parseWords("[echowords:1000|3,1000,1500]", lines))
        assertNull(LrcFiles.parseWords("[00:01.00]no tag", lines))
        assertNull(LrcFiles.parseWords("[echowords:oops|3,x]", lines))
        val found = FoundLyrics("s", listOf(Lyrics.Item("late", 300_000, 301_000)), listOf(listOf(Lyrics.Item("late", 300_000, 301_000))))
        assertNull(found.checked(200_000).words)
        assertEquals(found, found.checked(310_000))
    }

    @Test
    fun `missing, empty or huge files give no lyrics`() {
        val audio = File(dir, "b.mp3")
        assertNull(LrcFiles.read(audio))
        LrcFiles.sidecar(audio).writeText("\n\n")
        assertNull(LrcFiles.read(audio))
        LrcFiles.sidecar(audio).writeText("x".repeat(600 * 1024))
        assertNull(LrcFiles.read(audio))
    }

    @Test
    fun `BetterLyrics is asked first`() {
        assertEquals(0, LyricsFetcher.preferred(emptyList()).size)
    }
}
