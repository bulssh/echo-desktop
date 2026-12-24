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
    fun messagesWithTheirValuesFilledInAreTranslated() {
        val before = I18n.language
        try {
            I18n.select("fr")
            assertEquals("L'extension « deezer » n'est pas installée", I18n.message("Extension 'deezer' is not installed"))
            assertEquals("Le téléchargement de « A (b) » a échoué : Flux indisponible", I18n.message("Download of \"A (b)\" failed: Stream is not available"))
            assertEquals("HTTP 500 from the server", I18n.message("HTTP 500 from the server"))
        } finally {
            I18n.select(before)
        }
    }

    @Test
    fun singularAndPluralAreNotSwapped() {
        // Languages whose plural is longer or differs clearly: the counts were swapped once in seven of them.
        val one = mapOf("el" to "κομμάτι", "fi" to "kappale", "hi" to "गाना", "sr" to "нумера", "sk" to "skladba", "ca" to "pista", "ta" to "பாடல்")
        one.forEach { (code, word) -> assertEquals("{} $word", I18n.texts(code)["{} track"], code) }
        for ((code, name) in I18n.languages.drop(2)) assertTrue(I18n.texts(code)["{} tracks"].orEmpty().contains("{}"), name)
    }

    @Test
    fun theSystemLanguageFindsTheNearestOne() {
        val expected = mapOf(
            "fr-CA" to "fr", "zh-HK" to "zh-TW", "zh-Hans-SG" to "zh-CN", "nn-NO" to "nb", "pt-BR" to "pt-BR", "pt-PT" to "pt",
            "he-IL" to "he", "id-ID" to "id", "eo" to "en",
            "hi-Latn-IN" to "hi-Latn", "hi-IN" to "hi", "be-BY" to "be", "fa-IR" to "fa",
        )
        expected.forEach { (tag, code) -> assertEquals(code, I18n.closest(Locale.forLanguageTag(tag)), tag) }
    }
}
