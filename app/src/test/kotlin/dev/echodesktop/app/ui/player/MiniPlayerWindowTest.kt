package dev.echodesktop.app.ui.player

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class MiniPlayerWindowTest {
    private fun window(lyrics: Boolean, position: WindowPosition) =
        MiniPlayerWindow(lyrics, WindowState(position = position, size = miniPlayerSize(lyrics)))

    @Test
    fun `hiding the lyrics opens a window already at its final size, bottom edge in place`() {
        val open = window(lyrics = true, WindowPosition(100.dp, 200.dp))
        val closed = open.toggled()
        assertFalse(closed.lyrics)
        assertEquals(MiniPlayerSize, closed.state.size)
        assertEquals(WindowPosition(100.dp, 200.dp + MiniLyricsHeight), closed.state.position)
    }

    @Test
    fun `a late resize event of the replaced window does not reach the new one`() {
        val open = window(lyrics = true, WindowPosition(100.dp, 200.dp))
        val closed = open.toggled()
        assertNotSame(open.state, closed.state)
        open.state.size = miniPlayerSize(lyrics = true)
        assertEquals(MiniPlayerSize, closed.state.size)
    }

    @Test
    fun `showing then hiding the lyrics comes back to the same place`() {
        val start = window(lyrics = false, WindowPosition(100.dp, 200.dp))
        assertTrue(start.toggled().lyrics)
        assertEquals(start.state.position, start.toggled().toggled().state.position)
    }

    @Test
    fun `a lyric cut by the edge of the strip is hidden, not sliced`() {
        assertEquals(1f, wholeLineAlpha(offset = 0, size = 22, start = 0, end = 88))
        assertEquals(1f, wholeLineAlpha(offset = 66, size = 22, start = 0, end = 88))
        assertEquals(0f, wholeLineAlpha(offset = -11, size = 22, start = 0, end = 88))
        assertEquals(0f, wholeLineAlpha(offset = 77, size = 22, start = 0, end = 88))
        assertEquals(0.5f, wholeLineAlpha(offset = -5, size = 30, start = 0, end = 88))
    }

    @Test
    fun `a position left to the system stays so`() {
        assertEquals(WindowPosition.PlatformDefault, window(lyrics = true, WindowPosition.PlatformDefault).toggled().state.position)
    }
}
