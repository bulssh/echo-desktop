package dev.echodesktop.app

import androidx.compose.ui.graphics.toArgb
import dev.echodesktop.app.ui.m3.IconShade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The icons are written by hand in the resources: they must be the ones that the settings show. */
class IconShadesTest {
    private val main = File("src/main")

    @Test
    fun `each shade has its entry in the list of apps, and one only is there at first`() {
        val entries = Regex("<activity-alias android:name=\"([^\"]+)\"[^>]*>").findAll(File(main, "AndroidManifest.xml").readText()).toList()
        assertEquals(listOf(".MainActivity") + IconShade.entries.drop(1).map { ".icon.${it.name}" }, entries.map { it.groupValues[1] })
        assertEquals(listOf(".MainActivity"), entries.filter { "android:enabled=\"false\"" !in it.value }.map { it.groupValues[1] })
        entries.drop(1).zip(IconShade.entries.drop(1)).forEach { (entry, shade) -> assertTrue(shade.name, "android:icon=\"@mipmap/icon_${shade.key}\"" in entry.value) }
    }

    @Test
    fun `the colours are the same as in the settings`() {
        fun code(colour: androidx.compose.ui.graphics.Color) = "\"#%08X\"".format(colour.toArgb())
        for (shade in IconShade.entries.drop(1)) {
            val back = File(main, "res/drawable/icon_${shade.key}_background.xml").readText()
            assertTrue(shade.name, "startColor=${code(shade.top)}" in back && "endColor=${code(shade.bottom)}" in back)
            assertTrue(shade.name, "fillColor=${code(shade.ink)}" in File(main, "res/drawable/icon_${shade.key}_sign.xml").readText())
        }
    }
}
