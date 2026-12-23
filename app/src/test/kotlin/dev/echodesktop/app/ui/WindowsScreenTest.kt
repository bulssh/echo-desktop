package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.player.darkTextOver
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import javax.swing.JWindow
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsScreenTest {
    @Test
    fun `a few white letters do not make a dark background light`() {
        val pixels = IntArray(100) { if (it < 30) 0xFFFFFF else 0x101010 }
        assertTrue(assertNotNull(medianLightness(pixels)) < 0.1f)
        assertEquals(1f, medianLightness(IntArray(10) { 0xFFFFFF }))
        assertNull(medianLightness(IntArray(0)))
    }

    @Test
    fun `the text colour follows the screen and holds still in between`() {
        assertTrue(darkTextOver(0.95f, darkNow = false))
        assertFalse(darkTextOver(0.1f, darkNow = true))
        assertFalse(darkTextOver(0.5f, darkNow = false))
        assertTrue(darkTextOver(0.5f, darkNow = true))
    }

    @Test
    fun `a window sized for another zoom is noticed`() {
        val size = Dimension(340, 174)
        assertTrue(WindowsScreen.fits(425, 218, size, 1.25))
        assertFalse(WindowsScreen.fits(340, 174, size, 1.25))
    }

    @Test
    fun `reads how light the real screen is`() {
        assumeTrue(WindowsScreen.supported && !GraphicsEnvironment.isHeadless())
        for ((color, light) in listOf(Color.WHITE to true, Color.BLACK to false)) {
            lateinit var window: JWindow
            SwingUtilities.invokeAndWait {
                window = JWindow().apply {
                    contentPane.background = color
                    isAlwaysOnTop = true
                    setBounds(100, 100, 340, 174)
                    isVisible = true
                }
            }
            try {
                Thread.sleep(1_000)
                val lightness = assertNotNull(WindowsScreen.lightness(window, 88))
                assertEquals(light, lightness > 0.5f, "$color read as $lightness")
            } finally {
                SwingUtilities.invokeAndWait { window.dispose() }
            }
        }
    }
}
