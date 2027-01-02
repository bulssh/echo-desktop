package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Track
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PinsTest {
    @TempDir lateinit var dir: File
    private val file get() = File(dir, "pins.json")

    @Test
    fun `every kind of item is found again after a restart, whatever its source, the latest first`() {
        val items = listOf<EchoMediaItem>(Playlist("1", "Mix", false), Album("1", "Album"), Artist("1", "Artist"), Radio("1", "Flow"), Track("1", "Station"))
        Pins(file).run { items.forEach { set("a", it, true) }; set("b", items[0], true); set("a", items[0], true) }
        val again = Pins(file)
        assertEquals(listOf("b") + List(5) { "a" }, again.all().value.map { it.extensionId })
        assertEquals(listOf(items[0]) + items.reversed(), again.all().value.map { it.item })
        // The same thing under the title it has today.
        again.set("a", Playlist("1", "Mix of today", false), false)
        assertFalse(again.contains("a", items[0]))
        assertTrue(again.contains("b", items[0]))
        assertTrue(again.contains("a", items[1]))
        assertEquals(5, Pins(file).all().value.size)
    }

    @Test
    fun `a pinned playlist follows its new name, at the same place, and nothing else gets pinned`() {
        val pins = Pins(file)
        listOf("1", "2").forEach { pins.set("a", Playlist(it, "Mix $it", false), true) }
        pins.update("a", Playlist("1", "Night", false))
        pins.update("a", Playlist("3", "Other", false))
        assertEquals(listOf("Mix 2", "Night"), Pins(file).all().value.map { it.item.title })
    }

    @Test
    fun `a pin that cannot be saved is not shown`() {
        val pins = Pins(File(File(dir, "file").apply { writeText("x") }, "pins.json"))
        assertFailsWith<Exception> { pins.set("a", Playlist("1", "Mix", false), true) }
        assertFalse(pins.contains("a", Playlist("1", "Mix", false)))
    }
}
