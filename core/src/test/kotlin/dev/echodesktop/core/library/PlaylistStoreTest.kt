package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.security.KeyFileCipher
import dev.echodesktop.core.security.SecretCipher
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaylistStoreTest {
    @TempDir lateinit var root: File
    private val dir get() = File(root, "playlists")

    private fun track(id: String, source: String = "a") =
        Track(id, "Title $id", artists = listOf(Artist("x", "Björk & 椎名")), extras = mapOf("source" to source),
            cover = "https://example.invalid/$id.jpg".toImageHolder(mapOf("Token" to "secret-value")),
            streamables = listOf(Streamable.server("s-$id", 0)))

    private fun store(cipher: SecretCipher? = null) = PlaylistStore(dir, cipher) { it.extras["source"] + ":" + it.id }
    private fun PlaylistStore.ids(id: String) = find(id)!!.tracks.map { it.id }

    @Test
    fun `playlists and likes are the same after a restart`() {
        val first = store()
        val p = first.create("Été 🎧", "notes")
        first.add(p.id, 0, listOf(track("1"), track("2", "b"), track("1")))
        first.setLiked(track("9"), true)
        first.create("Second", null)

        val again = store()
        assertEquals(first.all(), again.all())
        assertEquals(listOf("Liked", "Été 🎧", "Second"), again.all().map { it.title })
        assertEquals(listOf(track("1"), track("2", "b"), track("1")), again.find(p.id)!!.tracks)
    }

    @Test
    fun `likes are unique, newest first, and tell sources apart`() {
        val s = store()
        assertFalse(s.isLiked(track("1")))
        s.setLiked(track("1"), true)
        s.setLiked(track("2"), true)
        s.setLiked(track("1"), true)
        s.add(PlaylistStore.LIKED, 99, listOf(track("2"), track("3"), track("3")))
        assertEquals(listOf("2", "1", "3"), s.ids(PlaylistStore.LIKED))
        assertTrue(s.isLiked(track("1")))
        assertFalse(s.isLiked(track("1", "other")))
        s.setLiked(track("1", "other"), false)
        s.setLiked(track("2"), false)
        assertEquals(listOf("1", "3"), store().ids(PlaylistStore.LIKED))
    }

    @Test
    fun `tracks are moved and removed by position`() {
        val s = store()
        val p = s.create("P", null).id
        s.add(p, 0, listOf("1", "2", "3", "2").map { track(it) })
        s.move(p, s.find(p)!!.tracks, 0, 2)
        assertEquals(listOf("2", "3", "1", "2"), s.ids(p))
        s.remove(p, s.find(p)!!.tracks, listOf(3, 1))
        assertEquals(listOf("2", "1"), store().ids(p))
    }

    @Test
    fun `an outdated view never removes another track`() {
        val s = store()
        val p = s.create("P", null).id
        s.add(p, 0, listOf("1", "2", "3").map { track(it) })
        val shown = s.find(p)!!.tracks
        s.remove(p, shown, listOf(0))
        s.remove(p, shown, listOf(2)) // "3" is now second.
        assertEquals(listOf("2"), s.ids(p))
        assertFailsWith<IllegalStateException> { s.remove(p, shown, listOf(0)) }
        assertFailsWith<IllegalStateException> { s.remove(p, shown, listOf(12)) }
        assertEquals(listOf("2"), s.ids(p))
    }

    @Test
    fun `a write cut short leaves the previous version`() {
        val s = store()
        val p = s.create("P", null).id
        s.add(p, 0, listOf(track("1")))
        // What a kill during a write leaves behind: a partial temporary file next to the real one.
        File(dir, ".$p.json.tmp").writeText("{\"id\":\"")
        File(dir, ".new.json.bak.tmp").writeText("{")
        assertEquals(listOf("1"), store().ids(p))
        assertEquals(2, store().all().size)
    }

    @Test
    fun `a damaged file falls back to the version before and is kept aside`() {
        val s = store()
        val p = s.create("P", null).id
        s.add(p, 0, listOf(track("1")))
        s.add(p, 1, listOf(track("2")))
        File(dir, "$p.json").writeBytes(ByteArray(64))
        assertEquals(listOf("1"), store().ids(p))
        assertEquals(1, dir.list()!!.count { it.endsWith(".corrupt") })
        assertEquals(listOf("1"), store().ids(p)) // Restored on disk too.
        // One damaged playlist does not take the others with it.
        File(dir, "$p.json").writeText("nope")
        File(dir, "$p.json.bak").writeText("nope")
        s.create("Other", null)
        assertEquals(listOf("Liked", "Other"), store().all().map { it.title })
    }

    @Test
    fun `a change that cannot be saved is reported and not kept`() {
        root.mkdirs()
        dir.writeText("a file where the folder should be")
        val s = store()
        assertFailsWith<java.io.IOException> { s.create("P", null) }
        dir.delete()
        assertEquals(listOf("Liked"), s.all().map { it.title })
    }

    @Test
    fun `deleting removes the playlist for good, the liked tracks stay`() {
        val s = store()
        val p = s.create("P", null).id
        s.edit(p, "Renamed", "d")
        s.setCover(p, File(root, "c.jpg").apply { writeBytes(byteArrayOf(1)) })
        assertEquals("Renamed", store().find(p)!!.title)
        s.delete(p)
        assertNull(store().find(p))
        assertEquals(emptyList(), dir.list()!!.toList())
        assertFailsWith<IllegalArgumentException> { s.delete(PlaylistStore.LIKED) }
        assertFailsWith<IllegalArgumentException> { s.edit(PlaylistStore.LIKED, "x", null) }
        assertFailsWith<NoSuchElementException> { s.add(p, 0, listOf(track("1"))) }
    }

    @Test
    fun `the cover is copied, replaced and removed`() {
        val s = store()
        val p = s.create("P", null).id
        val source = File(root, "c.jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val first = s.coverFile(s.setCover(p, source))!!
        source.delete()
        assertEquals(2, first.length())
        val second = store().run { coverFile(setCover(p, File(root, "d.jpg").apply { writeBytes(byteArrayOf(3)) }))!! }
        assertFalse(first.exists())
        assertTrue(second.exists())
        val last = store()
        assertNull(last.coverFile(last.setCover(p, null)))
        assertFalse(second.exists())
    }

    @Test
    fun `moved files are replaced without duplicating a like`() {
        val s = store()
        s.setLiked(track("old"), true)
        s.setLiked(track("new"), true)
        val p = s.create("P", null).id
        s.add(p, 0, listOf(track("old"), track("kept")))
        s.replaceTracks { if (it.id == "old") track("new") else null }
        assertEquals(listOf("new"), store().ids(PlaylistStore.LIKED))
        assertEquals(listOf("new", "kept"), store().ids(p))
    }

    @Test
    fun `downloaded tracks end up in the order of the album, whatever the order they arrive in`() {
        val order = { t: Track -> t.id.toIntOrNull() }
        fun collect(id: String) = store().collect("a:album", StoredPlaylist("", "Album"), track(id), order)
        listOf("3", "1", "2", "1").forEach { collect(it) }
        val p = collect("4").id
        assertEquals(listOf("1", "2", "3", "4"), store().ids(p))
        store().run { add(p, 4, listOf(track("mine"))); remove(p, find(p)!!.tracks, listOf(1)) }
        collect("5")
        assertEquals(listOf("1", "3", "4", "mine", "5"), store().ids(p))
        assertEquals(listOf("Liked", "Album"), store().all().map { it.title })
        store().delete(p)
        assertEquals(listOf("5"), store().ids(collect("5").id))
    }

    @Test
    fun `with a key nothing readable is written`() {
        val cipher = KeyFileCipher(File(root, "key"))
        val s = store(cipher)
        val p = s.create("Visible title", null).id
        s.add(p, 0, listOf(track("1")))
        dir.listFiles()!!.forEach { assertFalse("secret-value" in it.readText() || "Visible title" in it.readText()) }
        assertEquals(listOf("1"), store(cipher).ids(p))
        assertFailsWith<java.io.IOException> { store(null).all() } // The key is missing: nothing is set aside
        assertFailsWith<java.io.IOException> { store(null).setLiked(track("2"), true) } // or overwritten.
        assertEquals(listOf("1"), store(cipher).ids(p))
    }

    @Test
    fun `changes from several threads are all kept`() {
        val s = store()
        val p = s.create("P", null).id
        (1..4).map { t -> Thread { repeat(10) { s.add(p, 0, listOf(track("$t-$it"))) } }.apply { start() } }.forEach { it.join() }
        assertEquals(40, store().ids(p).toSet().size)
    }
}
