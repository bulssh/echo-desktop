package dev.echodesktop.app.ui.m3

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledIfSystemProperty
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

    @AfterEach
    fun back() = Look.peek(File(dir, "none.json"))

    @Test
    @DisabledIfSystemProperty(named = "echo.style", matches = ".+")
    fun `the look is known before the settings are loaded, and is Light by default`() {
        val settings = File(dir, "settings.json")
        Look.peek(settings)
        assertEquals(AppStyle.Light, Look.style)
        for ((text, style) in listOf(
            """{"volume":3,"app_style":"material3"}""" to AppStyle.Material3,
            """{ "app_style" : "material3" }""" to AppStyle.Material3,
            """{"app_style":"light"}""" to AppStyle.Light,
            """{"app_style":"gone"}""" to AppStyle.Light,
            "not json" to AppStyle.Light,
        )) {
            settings.writeText(text)
            Look.peek(settings)
            assertEquals(style, Look.style, text)
        }
    }

    @Test
    @DisabledIfSystemProperty(named = "echo.style", matches = ".+")
    fun `a new installation opens in Material 3 and offers the choice, an existing one keeps its look`() {
        fun store(name: String) = dev.echodesktop.core.settings.KeyValueStore(File(dir, name))
        val new = store("new.json")
        Look.firstLaunch()
        assertEquals(AppStyle.Material3, Look.style)
        Look.load(new)
        assertEquals(AppStyle.Material3, Look.style)
        assertEquals(true, new.getBoolean(Look.KEY_OFFER))
        val old = store("old.json")
        Look.load(old)
        assertEquals(AppStyle.Light, Look.style)
        assertEquals(null, old.getBoolean(Look.KEY_OFFER))
    }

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
