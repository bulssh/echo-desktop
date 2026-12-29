package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.i18n.I18n
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleTest {
    private val before = I18n.language

    @AfterTest
    fun restore() { I18n.select(before) }

    @Test
    fun `a number of tracks written in English follows the language of Echo`() {
        I18n.select("fr")
        assertEquals("50 titres • 26/12/2026", inOurWords("50 Songs • 26/12/2026"))
        assertEquals("1 titre", inOurWords("1 song"))
    }

    @Test
    fun `anything else is left as it is`() {
        I18n.select("fr")
        assertEquals("50 titres - 183 892 fans", inOurWords("50 titres - 183 892 fans"))
        assertEquals("100 Songsters", inOurWords("100 Songsters"))
    }
}
