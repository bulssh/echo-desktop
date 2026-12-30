package dev.echodesktop.app.ui

import org.junit.jupiter.api.Test
import java.awt.Dimension
import java.awt.Rectangle
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScreenFitTest {
    private val large = Dimension(1920, 1032)
    private val small = Dimension(1536, 816)

    @Test
    fun `a window takes the same share of a smaller screen`() {
        assertEquals(Dimension(1024, 640), ScreenFit.fitted(Dimension(1280, 800), large, small))
        // Nearly the whole large screen: nearly the whole small one.
        assertEquals(Dimension(1413, 751), ScreenFit.fitted(Dimension(1900, 1020), large, small))
    }

    @Test
    fun `a window is not made too small, nor larger by itself than at the first start`() {
        assertEquals(Dimension(1000, 640), ScreenFit.fitted(Dimension(1280, 800), Dimension(3840, 2112), small))
        assertEquals(Dimension(1280, 800), ScreenFit.fitted(Dimension(1200, 700), small, Dimension(3840, 2112)))
        // Made small on purpose: it stays so.
        val narrow = ScreenFit.fitted(Dimension(400, 600), large, small)
        assertEquals(Dimension(400, 600), narrow)
    }

    @Test
    fun `the window stays inside the screen, under the mouse when there is room`() {
        val usable = Rectangle(1920, 0, 1536, 816)
        assertEquals(Rectangle(2128, 50, 1024, 640), ScreenFit.placed(Rectangle(2000, 50, 1280, 800), Dimension(1024, 640), usable))
        val low = ScreenFit.placed(Rectangle(2700, 500, 1280, 800), Dimension(1024, 640), usable)
        assertTrue(usable.contains(low), "$low")
        val same = Rectangle(1800, -5, 1025, 641)
        assertEquals(same, ScreenFit.placed(same, Dimension(1024, 640), usable))
    }
}
