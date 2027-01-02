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
        assertEquals(SungLanguage.Dutch, Phonemes.language(listOf("Ik weet niet waar het schip is", "maar jij bent hier en de zee is van mij")))
        assertEquals(SungLanguage.Portuguese, Phonemes.language(listOf("Eu não sei onde você está", "mas o mar é tão grande")))
        assertEquals(SungLanguage.Swedish, Phonemes.language(listOf("Jag vet inte var båten är", "men havet är så stort")))
        assertEquals(SungLanguage.Polish, Phonemes.language(listOf("Nie wiem gdzie jest mój statek", "ale morze jest tak wielkie")))
        assertNull(Phonemes.language(listOf("静かな夜", "きょう")))
        assertNull(Phonemes.language(listOf("", "♪")))
    }

    @Test
    fun `a language without rules of its own is not taken for another`() {
        val finnish = listOf("Meri on tyyni ja laiva tulee kotiin", "yö laskeutuu hiljaa kaupungin ylle", "valot syttyvät ikkunoihin yksi kerrallaan", "ja minä odotan sinua laiturilla")
        assertEquals(SungLanguage.Other, Phonemes.language(finnish))
    }

    @Test
    fun `a line may be in another language than the song`() {
        assertEquals(SungLanguage.English, Phonemes.languageOf("The boats are coming home to me", SungLanguage.French))
        assertEquals(SungLanguage.French, Phonemes.languageOf("La mer est calme et je suis là", SungLanguage.French))
        // Too little to tell.
        assertEquals(SungLanguage.French, Phonemes.languageOf("Oh, baby", SungLanguage.French))
    }

    @Test
    fun `a sound is helped by those it is taken for`() {
        val frame = FloatArray(Phonemes.CLASSES) { -9f }.also { it[Phonemes.of("o", SungLanguage.Dutch).first()] = 0f }
        assertContentEquals(frame, Phonemes.heard(frame, SungLanguage.English, exact = true))
        val dutch = Phonemes.heard(frame, SungLanguage.Dutch, exact = true)
        assertTrue(frame.indices.any { dutch[it] > frame[it] })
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
