package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Track
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayHistoryTest {
    private fun item(id: String) = QueueItem("ext", Track(id, "Title $id"))

    @Test
    fun `newest first, no immediate repeat, capped and persisted`() {
        val file = Files.createTempDirectory("history").resolve("history.json").toFile()
        val history = PlayHistory(file, max = 3)
        history.add(item("a"), 1)
        history.add(item("a"), 2)
        history.add(item("b"), 3)
        history.add(item("c"), 4)
        history.add(item("d"), 5)
        assertEquals(listOf("d", "c", "b"), history.items.value.map { it.item.track.id })
        assertEquals(listOf("d", "c", "b"), PlayHistory(file, max = 3).items.value.map { it.item.track.id })
        history.clear()
        assertEquals(0, PlayHistory(file).items.value.size)
    }
}
