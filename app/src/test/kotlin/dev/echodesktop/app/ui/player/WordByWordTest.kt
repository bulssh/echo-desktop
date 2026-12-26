package dev.echodesktop.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.common.models.Lyrics
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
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

    /** Two rows close to each other, the first one sung (red) and the second one not yet (blue). */
    private fun twoRows(first: String, second: String): PixelMap {
        val text = "$first\n$second"
        val words = listOf(SungWord(0, first.length, 0, 100), SungWord(first.length + 1, text.length, 1_000_000, 1_000_100))
        val scene = ImageComposeScene(300, 140, Density(1f)) {
            val measurer = rememberTextMeasurer()
            Box(Modifier.fillMaxSize().background(Color.Black).drawBehind {
                val line = measurer.measure(text, TextStyle(fontSize = 40.sp, lineHeight = 40.sp))
                drawWords(wordParts(line, words, measurer), 100_000, LyricLight(waiting = Color.Blue, sung = Color.Red, edge = Color.White))
            })
        }
        return try { scene.render(0).toComposeImageBitmap().toPixelMap() } finally { scene.close() }
    }

    @Test
    fun `a word leaves the letters of the row above alone`() {
        fun PixelMap.firstBlue() = (0 until height).first { y -> (0 until width).any { x -> this[x, y].blue > 0.2f } }
        fun PixelMap.lastRed() = (0 until height).last { y -> (0 until width).any { x -> this[x, y].red > 0.2f } }
        val plain = twoRows("nnnn", "nnnn")
        val hanging = twoRows("gygy", "nnnn")
        assertTrue(hanging.lastRed() > plain.lastRed() + 3, "the ends of g and y are in the colour of their word")
        assertEquals(plain.firstBlue(), hanging.firstBlue(), "no end of g or y in the colour of the row below")
    }
}
