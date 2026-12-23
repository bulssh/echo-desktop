package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.runBlocking
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.CleanupMode
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OfflinePlaylistsTest {
    @TempDir(cleanup = CleanupMode.NEVER) // Windows keeps the watched folder open.
    lateinit var root: File
    private val music get() = File(root, "Musique d'été").apply { mkdirs() }

    /** The extension as after a start of the application: only the files on disk are shared. */
    private fun start() = OfflineExtension(
        LocalLibrary(File(root, "data/index.json")), music, PlaylistStore(File(root, "data/offline")),
        PlaylistStore(File(root, "data/unified"), key = UnifiedExtension::trackKey),
    ).apply { setSettings(KeyValueStore(File(root, "data/settings.json")).apply { putInt("min_duration", 0) }) }

    private fun song(path: String, title: String, seconds: Int = 1): File = File(music, path).apply {
        parentFile.mkdirs()
        val pcm = ByteArray(8000 * 2 * seconds)
        AudioSystem.write(AudioInputStream(ByteArrayInputStream(pcm), AudioFormat(8000f, 16, 1, true, false), pcm.size / 2L), AudioFileFormat.Type.WAVE, this)
        AudioFileIO.read(this).apply {
            tagOrCreateAndSetDefault.apply {
                setField(FieldKey.TITLE, title); setField(FieldKey.ARTIST, "Artist A; Artist B"); setField(FieldKey.ALBUM, "Album")
            }
            commit()
        }
    }

    private suspend fun OfflineExtension.track(title: String): Track =
        loadLibraryFeed().let { it.getPagedData(it.tabs.first { t -> t.id == "tracks" }) }.pagedData.loadAll()
            .map { (it as Shelf.Item).media as Track }.first { it.title == title }

    @Test
    fun `playlists and likes survive a restart and a rescan`() = runBlocking {
        song("a.wav", "One"); song("b.wav", "Two")
        val first = start()
        first.ensureScanned(true)
        val playlist = first.createPlaylist("Route", null)
        first.addTracksToPlaylist(playlist, emptyList(), 0, listOf(first.track("Two"), first.track("One")))
        first.likeItem(first.track("One"), true)

        val again = start()
        again.ensureScanned(true)
        assertEquals(listOf("Two", "One"), again.loadTracks(again.loadPlaylist(playlist)).loadAll().map { it.title })
        assertTrue(again.isItemLiked(again.track("One")))
        assertFalse(again.isItemLiked(again.track("Two")))
        val feed = again.loadLibraryFeed()
        val shown = feed.getPagedData(feed.tabs.last()).pagedData.loadAll().map { (it as Shelf.Item).media }
        assertEquals(listOf(1L, 2L), shown.map { (it as dev.brahmkshatriya.echo.common.models.Playlist).trackCount })
        assertEquals(listOf(false, true), again.listEditablePlaylists(again.track("Two")).map { it.second })
        assertEquals(setOf("One", "Two"), again.loadTracks(again.loadRadio(again.radio(playlist, null))).loadAll().map { it.title }.toSet())
    }

    @Test
    fun `new tags are shown, a missing file stays listed and a moved one is followed`() = runBlocking {
        val kept = song("a.wav", "One"); val moved = song("b.wav", "Two", 2); val gone = song("c.wav", "Three", 3)
        val first = start()
        first.ensureScanned(true)
        val playlist = first.createPlaylist("P", null)
        first.addTracksToPlaylist(playlist, emptyList(), 0, listOf("One", "Two", "Three").map { first.track(it) })
        first.likeItem(first.track("Two"), true)
        val mixed = PlaylistStore(File(root, "data/unified"), key = UnifiedExtension::trackKey)
        with(UnifiedExtension) { mixed.setLiked(first.track("Two").tag(OfflineExtension.ID), true) }

        AudioFileIO.read(kept).apply { tag.setField(FieldKey.TITLE, "One, live"); commit() }
        kept.setLastModified(kept.lastModified() + 5000)
        val target = File(music, "New folder/renamed.wav").apply { parentFile.mkdirs() }
        assertTrue(moved.renameTo(target) && gone.delete())

        val again = start()
        again.ensureScanned(true)
        val tracks = again.loadTracks(playlist).loadAll()
        assertEquals(listOf("One, live", "Two", "Three"), tracks.map { it.title })
        assertEquals(target.absolutePath, tracks[1].id)
        assertTrue(again.isItemLiked(tracks[1]))
        val followed = PlaylistStore(File(root, "data/unified")).find(PlaylistStore.LIKED)!!.tracks.single()
        assertEquals(target.absolutePath, followed.id)
        assertEquals(OfflineExtension.ID, followed.extras[UnifiedExtension.KEY])
        // The missing one can still be removed from the list as it is shown.
        again.removeTracksFromPlaylist(playlist, tracks, listOf(2))
        assertEquals(2, again.loadTracks(playlist).loadAll().size)
    }

    @Test
    fun `the liked tracks playlist cannot be renamed or deleted`() = runBlocking {
        val offline = start()
        val liked = offline.listEditablePlaylists(null).single().first
        assertTrue(LocalPlaylists.isFixed(liked))
        assertFailsWith<ClientException.NotSupported> { offline.deletePlaylist(liked) }
        assertFailsWith<ClientException.NotSupported> { offline.editPlaylistMetadata(liked, "x", null) }
        Unit
    }
}
