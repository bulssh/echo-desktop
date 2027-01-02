package dev.echodesktop.app.ui.m3

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class Material3LookTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `the icon file holds one readable picture per size`() {
        val file = ByteBuffer.wrap(FlowerArt.iconFile()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(listOf<Short>(0, 1), listOf(file.getShort(0), file.getShort(2)))
        val sizes = (0 until file.getShort(4)).map { i ->
            val entry = 6 + 16 * i
            val png = ByteArray(file.getInt(entry + 8)).also { file.get(file.getInt(entry + 12), it) }
            ImageIO.read(ByteArrayInputStream(png)).width.also { assertEquals(it.toByte(), file.get(entry)) }
        }
        assertEquals(FlowerArt.SIZES + 256, sizes)
    }

    @Test
    fun `the icon takes the colours of the player and its sign changes while playing`() {
        fun pixels(playing: Float, colours: FlowerColours) = FlowerArt.frame(48, playing, colours).let { it.getRGB(0, 0, 48, 48, null, 0, 48).toList() }
        val green = FlowerColours(Color(0xFF4CD97B), Color(0xFF00210B))
        val still = pixels(0f, green)
        assertTrue(green.petals.toArgb() in still)
        assertTrue(green.sign.toArgb() in still)
        assertNotEquals(still, pixels(1f, green))
        assertNotEquals(still, pixels(0f, FlowerColours.Echo))
    }

    @Test
    fun `the shortcuts take a new icon file when the colour changes to the eye`() {
        fun file(argb: Long) = TaskbarFlower.fileOf(FlowerColours(Color(argb), Color.Black))
        assertEquals("Echo-player-187-153-136.ico", file(0xFFBA9A84))
        assertEquals(file(0xFFBA9A84), file(0xFFBC9B86))
        assertNotEquals(file(0xFFBA9A84), file(0xFF4AA8FF))
    }
}
