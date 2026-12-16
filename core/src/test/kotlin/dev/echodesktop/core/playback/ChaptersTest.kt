package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Chapter
import kotlin.test.Test
import kotlin.test.assertEquals

class ChaptersTest {
    @Test
    fun `invalid chapters are dropped and the rest sorted`() {
        val result = Chapters.sanitize(
            listOf(
                Chapter("b", 5000),
                Chapter("negative", -1),
                Chapter("ends before start", 100, 50),
                Chapter("a", 0, 5000, Chapter.SkipType.SKIP),
                Chapter("duplicate", 5000),
                Chapter("x".repeat(1000), 9000),
            ),
        )
        assertEquals(listOf(0L, 5000L, 9000L), result.map { it.startTime })
        assertEquals(200, result.last().name.length)
    }

    @Test
    fun `chapter at a position`() {
        val state = PlayerUiState(chapters = listOf(Chapter("intro", 0), Chapter("song", 30_000)))
        assertEquals("intro", state.chapterAt(10_000)?.name)
        assertEquals("song", state.chapterAt(30_000)?.name)
    }
}
