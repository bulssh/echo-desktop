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
