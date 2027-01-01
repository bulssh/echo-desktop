package dev.echodesktop.app.platform

import dev.echodesktop.app.ui.m3.IconChoice
import dev.echodesktop.app.ui.m3.IconShade
import dev.echodesktop.core.settings.KeyValueStore
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ChosenIconTest {
    @TempDir
    lateinit var dir: File
    private val settings get() = File(dir, "settings.json")

    @AfterEach
    fun back() = ChosenIcon.peek(File(dir, "none.json"))

    private fun picture(name: String, type: Int, colour: Color): File = File(dir, name).also { file ->
        val image = BufferedImage(300, 200, type)
        image.createGraphics().apply { color = colour; fillRect(50, 0, 200, 200); dispose() }
        ImageIO.write(image, file.extension, file)
    }

    @Test
    fun `the icon is known before the settings are loaded`() {
        for ((text, shade) in listOf("""{"app_icon":"red"}""" to IconShade.Red, """{"app_icon":"auto"}""" to null, """{"app_icon":"gone"}""" to null, "not json" to null)) {
            settings.writeText(text)
            ChosenIcon.peek(settings)
            assertEquals(shade, (ChosenIcon.state.value as? ChosenIcon.Shade)?.shade, text)
        }
        // The settings of another computer, without its picture.
        settings.writeText("""{"app_icon":"own"}""")
        ChosenIcon.peek(settings)
        assertNull(ChosenIcon.state.value)
    }

    @Test
    fun `a picture of the user becomes a square icon`() {
        val store = KeyValueStore(settings)
        ChosenIcon.chooseOwn(store, dir, picture("photo.jpg", BufferedImage.TYPE_INT_RGB, Color.RED))
        val photo = assertIs<ChosenIcon.Own>(ChosenIcon.state.value)
        assertEquals(IconChoice.OWN, store.getString(IconChoice.KEY))
        val icon = photo.picture(64)
        assertEquals(64, icon.width)
        assertEquals(0, Color(icon.getRGB(0, 0), true).alpha, "round corners")
        // The black sides of the photo are cut.
        Color(icon.getRGB(1, 32), true).let { assertEquals(true, it.red > 240 && it.green < 20, "$it") }

        ChosenIcon.chooseOwn(store, dir, picture("logo.png", BufferedImage.TYPE_INT_ARGB, Color.BLUE))
        val logo = assertIs<ChosenIcon.Own>(ChosenIcon.state.value)
        assertEquals(255, Color(logo.picture(64).getRGB(0, 0), true).alpha, "a logo keeps its own shape")
        assertNotEquals(photo.file, logo.file)

        ChosenIcon.peek(settings.also { it.writeText("""{"app_icon":"own"}""") })
        assertEquals(logo.file, assertIs<ChosenIcon.Own>(ChosenIcon.state.value).file)
    }

    @Test
    fun `a file that is not a picture changes nothing`() {
        val store = KeyValueStore(settings)
        ChosenIcon.choose(store, dir, IconShade.Green.key)
        assertFailsWith<IllegalStateException> { ChosenIcon.chooseOwn(store, dir, File(dir, "bad.png").apply { writeText("text") }) }
        assertEquals(ChosenIcon.Shade(IconShade.Green), ChosenIcon.state.value)
    }
}
