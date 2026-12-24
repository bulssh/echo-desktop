package dev.echodesktop.app.i18n

import kotlin.test.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrTest {
    @Test
    fun placeholdersKeepBackslashesAndDollarSigns() {
        assertEquals("""saved in C:\Users\me\Music $1""", tr("saved in {} {}", """C:\Users\me\Music""", "$1"))
    }

    @Test
    fun everyLanguageHasItsTextsAndKeepsThePlaceholders() {
        val holes = Regex("\\{}")
        for ((code, name) in I18n.languages.drop(2)) {
            val texts = I18n.texts(code)
            assertTrue(texts.size > 400, "$name: ${texts.size} texts")
            for ((english, text) in texts) {
                assertTrue(text.isNotBlank(), "$name: empty text for $english")
                assertEquals(holes.findAll(english).count(), holes.findAll(text).count(), "$name: $english")
            }
        }
    }

    @Test
    fun theSystemLanguageFindsTheNearestOne() {
        val expected = mapOf(
            "fr-CA" to "fr", "zh-HK" to "zh-TW", "zh-Hans-SG" to "zh-CN", "nn-NO" to "nb", "pt-BR" to "pt-BR", "pt-PT" to "pt",
            "he-IL" to "he", "id-ID" to "id", "eo" to "en",
        )
        expected.forEach { (tag, code) -> assertEquals(code, I18n.closest(Locale.forLanguageTag(tag)), tag) }
    }
}
