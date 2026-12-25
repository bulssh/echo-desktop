package dev.echodesktop.app.ui.player

import dev.brahmkshatriya.echo.common.models.Lyrics
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WordByWordTest {
    private fun word(text: String, start: Long, end: Long) = Lyrics.Item(text, start, end)

    @Test
    fun `each word lights up its own letters, without the spaces`() {
        val words = sungWords("Hello bright world", listOf(word("Hello ", 0, 400), word("bright", 400, 900), word(" world", 900, 1_500)))
        assertEquals(listOf(0 to 5, 6 to 12, 13 to 18), words.map { it.from to it.to })
        assertEquals(listOf(0L, 400L, 900L), words.map { it.start })
    }

    @Test
    fun `a line whose words are not its own is lit as a whole`() {
        assertTrue(sungWords("Hello", emptyList()).isEmpty())
        assertTrue(sungWords("Hello", listOf(word("Bye", 0, 100))).isEmpty())
    }

    @Test
    fun `a word without a length still has a duration`() {
        assertEquals(1L, sungWords("a", listOf(word("a", 100, 100))).single().let { it.end - it.start })
        assertTrue(sungWords("a", listOf(word("a", -1, -1))).isEmpty())
    }

    @Test
    fun `a word is raised while it is sung, then settles`() {
        assertEquals(0f, swell(100, 100, 500))
        assertTrue(swell(400, 100, 500) > 0.8f)
        assertTrue(swell(3_000, 100, 500) < 0.01f)
    }
}
