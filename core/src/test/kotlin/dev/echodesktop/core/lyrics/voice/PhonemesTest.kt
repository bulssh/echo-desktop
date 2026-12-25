package dev.echodesktop.core.lyrics.voice

import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhonemesTest {
    @Test
    fun `the language comes from the common words`() {
        assertEquals(SungLanguage.English, Phonemes.language(listOf("The boats are coming home to me", "and all the lights are on")))
        assertEquals(SungLanguage.French, Phonemes.language(listOf("La mer est calme et je suis là", "avec toi dans la nuit")))
        assertEquals(SungLanguage.German, Phonemes.language(listOf("Ich bin nicht müde", "und das Meer ist so still")))
        assertEquals(SungLanguage.Spanish, Phonemes.language(listOf("El mar no me espera", "pero yo quiero que vuelvas")))
        assertEquals(SungLanguage.Italian, Phonemes.language(listOf("Il mare non mi aspetta", "ma io sono qui con te")))
        assertNull(Phonemes.language(listOf("静かな夜", "きょう")))
        assertNull(Phonemes.language(listOf("", "♪")))
    }

    @Test
    fun `words that sound the same have the same sounds`() {
        fun same(a: String, b: String, language: SungLanguage) = assertContentEquals(Phonemes.of(a, language), Phonemes.of(b, language), "$a / $b")
        same("vers", "vert", SungLanguage.French)
        same("chante", "chantes", SungLanguage.French)
        same("Eau,", "au", SungLanguage.French)
        same("vaca", "baca", SungLanguage.Spanish)
        same("night", "nite", SungLanguage.English)
        same("Rad", "Rat", SungLanguage.German)
    }

    @Test
    fun `any word has sounds the model knows, and signs have none`() {
        val words = listOf("rhythm", "l'été", "Straße", "ñandú", "x", "'cause", "naïve", "ża", "24", "don’t", "ooooh", "zzz", "e", "h")
        for (language in SungLanguage.entries) for (word in words) {
            val sounds = Phonemes.of(word, language)
            assertTrue(sounds.isNotEmpty() && sounds.all { it in 0..Phonemes.OTHER && it != Phonemes.SPACE }, "$word in $language: ${sounds.toList()}")
        }
        assertEquals(0, Phonemes.of("♪", SungLanguage.English).size)
        assertEquals(0, Phonemes.of("-", SungLanguage.French).size)
    }
}
