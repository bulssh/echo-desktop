package dev.echodesktop.app.ui.m3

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
    fun `the petals repeat after a period and the sign changes while playing`() {
        fun pixels(angle: Float, playing: Float) = FlowerArt.frame(32, angle, playing).let { it.getRGB(0, 0, 32, 32, null, 0, 32).toList() }
        val still = pixels(0f, 0f)
        assertNotEquals(still, pixels(20f, 0f))
        assertNotEquals(still, pixels(0f, 1f))
        val turned = pixels(FlowerArt.PERIOD, 0f)
        assertTrue(still.zip(turned).all { (a, b) -> (0..24 step 8).all { kotlin.math.abs((a ushr it and 0xFF) - (b ushr it and 0xFF)) <= 3 } })
    }
}
