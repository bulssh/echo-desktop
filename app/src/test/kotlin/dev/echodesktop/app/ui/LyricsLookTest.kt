package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.app.ui.player.currentLine
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class LyricsLookTest {
    private val lines = listOf(Lyrics.Item("a", 1000, 2000), Lyrics.Item("b", 2000, 3000), Lyrics.Item("c", 3000, 4000))

    @Test
    fun `current line follows the position`() {
        assertEquals(-1, currentLine(lines, 500))
        assertEquals(0, currentLine(lines, 1000))
        assertEquals(1, currentLine(lines, 2999))
        assertEquals(2, currentLine(lines, 99_000))
    }
}
