package dev.echodesktop.app.ui.player

import androidx.compose.ui.graphics.Color
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toResourceUriImageHolder
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertNull
import java.awt.Color as Ink

class PaletteTest {
    @TempDir
    lateinit var dir: File

    /** A cover in [back], with a square of [side] pixels out of 320 in [mark]. */
    private fun cover(back: Ink, mark: Ink, side: Int) = BufferedImage(320, 320, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().apply {
            color = back
            fillRect(0, 0, 320, 320)
            color = mark
            fillRect(0, 0, side, side)
            dispose()
        }
    }

    @Test
    fun `a cover in black, white and greys gives a neutral accent`() {
        for (back in listOf(Ink(24, 26, 22), Ink.WHITE, Ink(120, 120, 124))) {
            assertEquals(Palette.Neutral, Palette.fromPixels(cover(back, Ink.BLACK, 160), neutral = true))
            assertNull(Palette.fromPixels(cover(back, Ink.BLACK, 160)))
        }
    }

    @Test
    fun `a small coloured mark does not tint the window, a real part of the cover does`() {
        assertEquals(Palette.Neutral, Palette.fromPixels(cover(Ink.WHITE, Ink.RED, 40), neutral = true))
        assertEquals(Color.Red, Palette.fromPixels(cover(Ink.WHITE, Ink.RED, 120), neutral = true))
    }

    @Test
    fun `the cover of a local file gives its colour`() {
        val file = File(dir, "cover \u00e9.png")
        ImageIO.write(cover(Ink.BLUE, Ink.BLUE, 0), "png", file)
        assertEquals(Color.Blue, runBlocking { Palette.dominant(file.toURI().toString().toResourceUriImageHolder()) })
    }
}
