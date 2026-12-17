package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.app.ui.player.currentLine
import dev.echodesktop.app.ui.player.lineLook
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LyricsLookTest {
    private val lines = listOf(Lyrics.Item("a", 1000, 2000), Lyrics.Item("b", 2000, 3000), Lyrics.Item("c", 3000, 4000))

    @Test
    fun `current line follows the position`() {
        assertEquals(-1, currentLine(lines, 500))
        assertEquals(0, currentLine(lines, 1000))
        assertEquals(1, currentLine(lines, 2999))
        assertEquals(2, currentLine(lines, 99_000))
    }

    @Test
    fun `sung line is sharp and other lines fade and blur with distance`() {
        val sung = lineLook(0, focus = true)
        assertEquals(1f, sung.alpha)
        assertEquals(0f, sung.blurDp)
        val near = lineLook(1, focus = true)
        val far = lineLook(-6, focus = true)
        assertTrue(near.alpha > far.alpha && near.blurDp < far.blurDp)
        assertTrue(far.alpha >= 0.22f && far.blurDp <= 3.6f)
    }

    @Test
    fun `browsing by hand or plain lyrics are never blurred`() {
        assertEquals(0f, lineLook(3, focus = false).blurDp)
        assertEquals(0f, lineLook(null, focus = true).blurDp)
    }
}
