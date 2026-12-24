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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SavedItemsTest {
    @TempDir lateinit var dir: File
    private fun open() = SavedItems(File(dir, "saved.json")) { it.javaClass.simpleName + it.id }

    @Test
    fun `every kind of item is found again after a restart, the latest first`() {
        val items = listOf<EchoMediaItem>(Track("1", "T"), Album("1", "A"), Artist("1", "B"), Playlist("1", "P", false), Radio("1", "R"))
        open().run { items.forEach { set(it, true); set(it, true) } }
        assertEquals(items.reversed(), open().all())
        open().set(Album("1", "renamed since"), false)
        assertFalse(open().contains(Album("1", "A")))
        assertTrue(open().contains(Track("1", "T")))
    }

    @Test
    fun `a damaged file falls back to the version before`() {
        open().run { set(Track("1", "T"), true); set(Track("2", "T"), true) }
        File(dir, "saved.json").writeText("[{")
        assertEquals(listOf("1"), open().all().map { it.id })
        assertTrue(dir.list()!!.any { it.endsWith(".corrupt") })
    }

    @Test
    fun `moved files are followed`() {
        open().run { set(Track("old", "T"), true); set(Track("new", "T"), true) }
        open().replaceTracks { if (it.id == "old") Track("new", "T") else null }
        assertEquals(listOf("new"), open().all().map { it.id })
    }
}
