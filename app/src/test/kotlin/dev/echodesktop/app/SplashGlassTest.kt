package dev.echodesktop.app

import androidx.compose.ui.graphics.toArgb
import dev.echodesktop.app.ui.m3.FlowerColours
import org.junit.jupiter.api.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SplashGlassTest {
    private val side = SplashGlass.SIDE
    private val middle = side / 2 * side + side / 2

    private fun frost(pixel: (Int, Int) -> Int) = SplashGlass.frost(IntArray(side * side) { pixel(it % side, it / side) })

    private fun luminance(rgb: Int): Double {
        fun part(shift: Int) = ((rgb shr shift and 0xFF) / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    }

    @Test
    fun `the launcher's pictures have the size of the glass and only a point`() {
        for (percent in listOf(100, 125, 150, 175, 200, 225, 250, 300)) {
            val image = ImageIO.read(File("resources/windows/splash${if (percent == 100) "" else "@${percent}pct"}.png"))
            val size = (StartupSplash.PICTURE * percent / 100f).roundToInt()
            assertEquals(size, image.width)
            assertEquals(size, image.height)
            assertEquals(FlowerColours.Echo.petals.toArgb(), image.getRGB(size / 2, size / 2))
            assertEquals(0, image.getRGB(0, 0) ushr 24)
            val wide = (0 until size).count { image.getRGB(it, size / 2) ushr 24 > 127 }
            assertTrue(abs(wide - 2 * StartupSplash.POINT * percent / 100) < 2, "point of $wide pixels")
        }
    }

    @Test
    fun `the point of the launcher leaves no mark on the glass`() {
        val plain = frost { _, _ -> 0x808080 }
        val point = frost { x, y -> if (abs(x - side / 2) < 3 && abs(y - side / 2) < 3) 0x48A5FF else 0x808080 }
        assertEquals(plain.toList(), point.toList())
    }

    @Test
    fun `the detail of the screen disappears behind the glass, its large areas stay`() {
        // The outermost pixels are outside of the glass.
        val detail = frost { x, y -> if ((x + y) % 2 == 0) 0xFFFFFF else 0 }
            .filterIndexed { i, _ -> i % side in 4 until side - 4 && i / side in 4 until side - 4 }.map { it and 0xFF }
        assertTrue(detail.max() - detail.min() < 12)
        val halves = frost { x, _ -> if (x < side / 2) 0xFF0000 else 0x0000FF }
        assertTrue((halves[side * 5 + 5] shr 16 and 0xFF) > 100 && (halves[side * 5 + side - 5] and 0xFF) > 100)
        assertTrue(halves.all { it ushr 24 == 0xFF })
    }

    @Test
    fun `the flower stands out over any screen`() {
        val flower = luminance(FlowerColours.Echo.petals.toArgb())
        for (screen in listOf(0xFFFFFF, 0x000000, 0x808080, 0x48A5FF, 0xFFE000, 0x00FF00)) {
            val behind = luminance(frost { _, _ -> screen }[middle])
            val contrast = (max(flower, behind) + 0.05) / (min(flower, behind) + 0.05)
            assertTrue(contrast > 2.5, "contrast of $contrast over ${screen.toString(16)}")
        }
    }
}
