package dev.echodesktop.core.lyrics.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WordAlignerTest {
    private val frameMs = 35.0

    /** Moments, in ms, at which each word of these lines is sung: an odd rhythm that no estimate can guess. */
    private val sung = listOf(
        listOf("the" to 1_000L, "lantern" to 1_300L, "sways" to 4_200L, "above" to 4_700L, "me" to 5_200L),
        listOf("and" to 6_000L, "all" to 8_500L, "the" to 8_900L, "boats" to 9_200L, "come" to 9_700L, "home" to 10_100L),
        listOf("you" to 12_000L, "know" to 12_300L, "that" to 12_600L, "I" to 15_400L, "love" to 15_700L, "you" to 16_200L),
        listOf("keep" to 18_000L, "on" to 18_300L, "singing" to 20_600L),
        listOf("until" to 22_000L, "the" to 24_500L, "morning" to 24_800L, "light" to 25_500L),
    )

    private fun lines(shift: Long = 0) = sung.mapIndexed { i, words ->
        Lyrics.Item(words.joinToString(" ") { it.first }, words.first().second + shift, (sung.getOrNull(i + 1)?.first()?.second ?: 28_000L) + shift)
    }

    /** What a perfect ear hears: each sound for 70 ms, silence elsewhere. */
    private fun heard(loud: Boolean = true): HeardSounds {
        val frames = Array(900) { FloatArray(Phonemes.CLASSES) { -9f }.also { it[Phonemes.SILENCE] = -0.01f } }
        if (loud) for ((word, at) in sung.flatten()) Phonemes.of(word, SungLanguage.English).forEachIndexed { i, sound ->
            for (k in 0..1) frames[(at / frameMs).toInt() + 2 * i + k].let { it.fill(-9f); it[sound] = -0.01f }
        }
        return HeardSounds(frames.asList(), frameMs)
    }

    private fun assertPlaced(words: List<List<Lyrics.Item>>) = words.forEachIndexed { i, line ->
        assertEquals(sung[i].size, line.size)
        line.forEachIndexed { n, word -> assertTrue(abs(word.startTime - sung[i][n].second) <= 80, "${word.text}: ${word.startTime}, sung at ${sung[i][n].second}") }
        line.zipWithNext { a, b -> assertTrue(a.endTime <= b.startTime) }
    }

    @Test
    fun `each word is placed where it is sung`() = assertPlaced(WordAligner.align(lines(), heard())!!)

    @Test
    fun `lyrics that are all late or all early are put right`() {
        assertPlaced(WordAligner.align(lines(shift = -600), heard())!!)
        assertPlaced(WordAligner.align(lines(shift = 300), heard())!!)
    }

    @Test
    fun `a line given long before it is sung waits for the voice`() {
        // As if it started when the one before is over.
        val early = lines().mapIndexed { i, line -> if (i == 2) line.copy(startTime = line.startTime - 1_500) else line }
        assertPlaced(WordAligner.align(early, heard())!!)
    }

    @Test
    fun `the text is kept whole, signs and empty lines included`() {
        val lines = lines().toMutableList().also { it[1] = it[1].copy(text = "♪"); it[2] = it[2].copy(text = "You know – that I love you!") }
        val words = WordAligner.align(lines, heard())!!
        assertTrue(words[1].isEmpty())
        assertEquals(lines[2].text, words[2].joinToString("") { it.text })
    }

    @Test
    fun `without a voice the words keep an order and stay in their line`() {
        val lines = lines()
        WordAligner.align(lines, heard(loud = false))!!.forEachIndexed { i, line ->
            line.zipWithNext { a, b -> assertTrue(a.startTime < b.startTime) }
            assertTrue(line.isEmpty() || line.last().startTime < lines[i].endTime + 200)
        }
    }

    @Test
    fun `lyrics past the end of the sound, or in a script the model has not heard, are left alone`() {
        val far = lines().map { it.copy(startTime = it.startTime + 900_000, endTime = it.endTime + 900_000) }
        assertNull(WordAligner.align(far, heard()))
        assertNull(WordAligner.align(listOf(Lyrics.Item("静かな夜", 1_000, 4_000)), heard()))
        assertNull(WordAligner.align(listOf(Lyrics.Item("no time", -1, -1)), heard()))
    }
}
