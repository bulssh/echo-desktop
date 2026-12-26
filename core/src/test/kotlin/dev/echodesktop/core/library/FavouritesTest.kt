package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FavouritesTest {
    @TempDir lateinit var dir: File
    private val station = Track("1", "Rádio Um", streamables = listOf(Streamable.server("https://example.invalid/live", 0, "128 kbps", mapOf("hls" to "0"))))

    @Test
    fun `stations are found again after a restart, with their address, the latest first`() {
        Favourites(dir).run { set("radio", station, true); set("radio", Track("2", "Two"), true); set("radio", station, true) }
        val again = Favourites(dir)
        assertEquals(listOf("2", "1"), again.of("radio").value.map { it.id })
        assertEquals(station.streamables, again.of("radio").value.last().streamables)
        again.set("radio", Track("1", "renamed since"), false)
        assertFalse(again.contains("radio", "1"))
        assertEquals(listOf("2"), Favourites(dir).of("radio").value.map { it.id })
    }

    @Test
    fun `each source has its own, whatever its id looks like`() {
        val ids = listOf("radio", "Radio", "ra/dio", "..", "../radio", "con", "", "x".repeat(400))
        Favourites(dir).run { ids.forEachIndexed { i, id -> set(id, Track("$i", "T"), true) } }
        ids.forEachIndexed { i, id -> assertEquals(listOf("$i"), Favourites(dir).of(id).value.map { it.id }, id) }
        assertTrue(dir.listFiles()!!.count { it.extension == "json" } == ids.size)
    }

    @Test
    fun `a favourite that cannot be saved is not shown as one`() {
        val notAFolder = File(dir, "file").apply { writeText("x") }
        val favourites = Favourites(notAFolder)
        assertFailsWith<Exception> { favourites.set("radio", station, true) }
        assertFalse(favourites.contains("radio", "1"))
    }
}
