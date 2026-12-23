package dev.echodesktop.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import dev.brahmkshatriya.echo.common.models.Lyrics
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class MiniLyricLinesTest {
    // Letters without strokes above or below, so that rows of text stay apart in the picture.
    private val short = "nous nous"
    private val long = List(12) { "nous" }.joinToString(" ")

    private fun lines(vararg text: String) = text.mapIndexed { i, t -> Lyrics.Item(t, i * 4_000L, (i + 1) * 4_000L) }

    /** Brightest pixel of each row of text, from top to bottom. */
    private fun ImageComposeScene.rows(timeMs: Long): List<Float> {
        val map = render(timeMs * 1_000_000).toComposeImageBitmap().toPixelMap()
        val bright = (0 until map.height).map { y -> (0 until map.width).maxOf { x -> map[x, y].red } }
        val rows = mutableListOf<Float>()
        var previous = 0f
        for (value in bright) {
            if (value > 0.15f) {
                if (previous > 0.15f) rows[rows.lastIndex] = maxOf(rows.last(), value) else rows += value
            }
            previous = value
        }
        return rows
    }

    private fun show(lines: List<Lyrics.Item>, block: ImageComposeScene.(select: (Int) -> Unit) -> Unit) {
        var current by mutableIntStateOf(1)
        val ink = LyricInk(Color.White, Color.Black)
        val scene = ImageComposeScene(312, 120, Density(1f)) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                MiniLyricLines(lines, current, true, ink, TextStyle(), Modifier.fillMaxSize())
            }
        }
        try {
            repeat(5) { scene.render(it * 16_000_000L) }
            scene.block { current = it }
        } finally {
            scene.close()
        }
    }

    @Test
    fun `the lines before and after stay readable when every line takes two rows`() {
        show(lines(long, long, long, long)) {
            val rows = rows(200)
            assertEquals(6, rows.size, "$rows")
            assertTrue(rows.all { it > 0.5f }, "$rows")
            assertTrue(rows[2] > 0.9f && rows[3] > 0.9f, "$rows")
        }
    }

    @Test
    fun `a sung line of two rows keeps its short neighbours`() {
        show(lines(short, long, short)) {
            val rows = rows(200)
            assertEquals(4, rows.size, "$rows")
            assertTrue(rows.all { it > 0.5f }, "$rows")
        }
    }

    @Test
    fun `a line is fully bright from the moment it is sung`() {
        show(lines(long, long, long, long)) { select ->
            select(2)
            for (time in 200L..1_200L step 50) {
                val rows = rows(time)
                assertTrue(rows.count { it > 0.9f } >= 2, "at $time ms: $rows")
            }
        }
    }

    @Test
    fun `the scroll is shorter when lines follow each other quickly`() {
        val quick = listOf(Lyrics.Item("a", 0, 500), Lyrics.Item("b", 500, 600), Lyrics.Item("c", 600, 9_000), Lyrics.Item("d", 9_000, 9_500))
        assertEquals(250, lyricScrollMs(quick, 0))
        assertEquals(200, lyricScrollMs(quick, 1))
        assertEquals(700, lyricScrollMs(quick, 2))
        assertEquals(700, lyricScrollMs(quick, 3))
    }
}
