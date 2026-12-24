package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.DownloadContext
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Media.Companion.toServerMedia
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.library.SavedItems
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UnifiedExtensionTest {
    private class Fake(val name: String) : ExtensionClient, HomeFeedClient, TrackClient, LikeClient {
        val liked = mutableSetOf<String>()
        override suspend fun likeItem(item: EchoMediaItem, shouldLike: Boolean) {
            if (name == "two") throw ClientException.LoginRequired()
            if (shouldLike) liked += item.id else liked -= item.id
        }
        override suspend fun isItemLiked(item: EchoMediaItem) = item.id in liked

        override suspend fun getSettingItems(): List<Setting> = emptyList()
        override fun setSettings(settings: Settings) {}
        override suspend fun loadHomeFeed(): Feed<Shelf> = listOf<Shelf>(
            Shelf.Lists.Tracks("s", "Songs", listOf(Track("t-$name", "Song $name", album = Album("a", "Album")))),
        ).toFeed()
        override suspend fun loadTrack(track: Track, isDownload: Boolean) = track.copy(streamables = listOf(Streamable.server("url-$name", 0)))
        override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media {
            require(UnifiedExtension.KEY !in streamable.extras) { "tag leaked to the source extension" }
            return "https://example.invalid/${streamable.id}".toServerMedia()
        }
        override suspend fun loadFeed(track: Track): Feed<Shelf>? = null
    }

    @TempDir lateinit var dir: File
    private val fakes = listOf("one", "two").associateWith { Fake(it) }
    private var downloads = listOf<DownloadContext>()
    private var installed = listOf("one", "two")

    private fun ext(id: String) = MusicExtension(
        Metadata("x", "", ImportType.File, ExtensionType.MUSIC, id, id, "1", "", "t"),
        Injectable({ fakes.getValue(id) }, emptyList()),
    )

    private val unified by lazy { start() }

    /** The extension as after a start of the application. */
    private fun start() = UnifiedExtension(
        PlaylistStore(dir, key = UnifiedExtension::trackKey), SavedItems(File(dir, "saved.json"), key = UnifiedExtension::itemKey), { downloads },
    ) { installed.map(::ext) }
    private suspend fun UnifiedExtension.track(tab: Int): Track {
        val feed = loadHomeFeed()
        return (feed.getPagedData(feed.tabs[tab]).pagedData.loadAll().single() as Shelf.Lists.Tracks).list.single()
    }

    @Test
    fun `home has one tab per extension and items are routed back`() = runBlocking {
        val feed = unified.loadHomeFeed()
        assertEquals(listOf("one", "two"), feed.tabs.map { it.id })
        val shelf = feed.getPagedData(feed.tabs[1]).pagedData.loadAll().single() as Shelf.Lists.Tracks
        val track = shelf.list.single()
        assertEquals("two", track.extras[UnifiedExtension.KEY])
        assertEquals("two", track.album!!.extras[UnifiedExtension.KEY])
        val loaded = unified.loadTrack(track, false)
        assertEquals("url-two", loaded.streamables.single().id)
        val media = unified.loadStreamableMedia(loaded.streamables.single(), false)
        assertEquals("https://example.invalid/url-two", (media as Streamable.Media.Server).sources.single().id)
        assertEquals(2, feed.loadAll().size)
    }

    @Test
    fun `a playlist mixes services, survives a restart and plays from each source`() = runBlocking {
        val playlist = unified.createPlaylist("Mix", null)
        unified.addTracksToPlaylist(playlist, emptyList(), 0, listOf(unified.track(1), unified.track(0)))
        val again = start()
        val library = again.loadLibraryFeed()
        val shown = library.getPagedData(library.tabs.first()).pagedData.loadAll().filterIsInstance<Shelf.Item>().map { it.media as Playlist }
        assertEquals("Mix", shown.last().title)
        val tracks = again.loadTracks(again.loadPlaylist(shown.last())).loadAll()
        assertEquals(listOf("url-two", "url-one"), tracks.map { again.loadTrack(it, false).streamables.single().id })
        again.moveTrackInPlaylist(playlist, tracks, 0, 1)
        assertEquals(listOf("t-one", "t-two"), again.loadTracks(playlist).loadAll().map { it.id })
        assertFailsWith<ClientException.NotSupported> { again.addTracksToPlaylist(playlist, emptyList(), 0, listOf(Track("x", "x"))) }
        // A service removed since: its tracks stay in the playlist.
        installed = listOf("one")
        assertEquals(2, again.loadTracks(playlist).loadAll().size)
    }

    @Test
    fun `a like is kept here and passed on to the service when it can take it`() = runBlocking {
        val one = unified.track(0); val two = unified.track(1)
        unified.likeItem(one, true)
        unified.likeItem(two, true) // Not signed in there: still liked here.
        assertEquals(setOf("t-one"), fakes.getValue("one").liked)
        assertTrue(start().isItemLiked(two))
        unified.likeItem(one, false)
        assertFalse(unified.isItemLiked(one))
        assertEquals(emptySet(), fakes.getValue("one").liked)
        fakes.getValue("one").liked += "t-one" // Liked in the service itself.
        assertTrue(unified.isItemLiked(one))
        installed = listOf("one")
        unified.likeItem(two, false)
        assertFalse(unified.isItemLiked(two))
    }

    @Test
    fun `items of every service can be saved and are found by kind after a restart`() = runBlocking {
        val track = unified.track(0); val album = unified.track(1).album!!
        assertTrue(track.isSaveable && album.isSaveable)
        unified.saveToLibrary(track, true)
        unified.saveToLibrary(album, true)
        val again = start()
        assertTrue(again.isItemSaved(album))
        assertFalse(again.isItemSaved(unified.track(0).album!!)) // Same id, other service.
        val feed = again.category("Saved")
        assertEquals(3, feed.tabs.size)
        assertEquals(listOf(album, track), feed.getPagedData(feed.tabs[0]).pagedData.loadAll().map { (it as Shelf.Item).media })
        assertEquals(listOf<EchoMediaItem>(track), feed.getPagedData(feed.tabs[2]).pagedData.loadAll().map { (it as Shelf.Item).media })
        again.saveToLibrary(album, false)
        assertFalse(again.isItemSaved(album))
        assertFailsWith<ClientException.NotSupported> { again.saveToLibrary(Track("x", "x"), true) }
        Unit
    }

    private suspend fun UnifiedExtension.category(title: String): Feed<Shelf> {
        val library = loadLibraryFeed()
        return library.getPagedData(library.tabs.first()).pagedData.loadAll().filterIsInstance<Shelf.Category>().first { it.title == title }.feed!!
    }

    @Test
    fun `a downloaded album becomes one playlist, whether downloaded in its service or in Unified`() = runBlocking {
        val album = Album("a", "Album")
        val all = (0..2).map { DownloadContext("one", Track("$it", "T$it"), it, album) }
        val inUnified = with(UnifiedExtension) { DownloadContext(UnifiedExtension.ID, all[1].track.tag("one"), 1, album.tag("one")) }
        val single = DownloadContext("two", Track("s", "Single"), null, null)
        listOf(all[2], inUnified, all[0], single).forEach { downloads += it; unified.addDownload(it, all) }
        val playlist = unified.listEditablePlaylists(null).map { it.first }.single { it.title == "Album" }
        assertEquals("true", playlist.extras[OfflineExtension.KEY_LOCAL])
        val tracks = unified.loadTracks(playlist).loadAll()
        assertEquals(listOf("T0", "T1", "T2"), tracks.map { it.title })
        assertEquals(setOf<String?>("one"), tracks.map { it.extras[UnifiedExtension.KEY] }.toSet())
        assertEquals(listOf("Single", "Album"), unified.category("Downloads").run { getPagedData(tabs.first()) }.pagedData.loadAll().map { (it as Shelf.Item).media.title })
        // Downloading a playlist of Unified itself does not make a copy of it.
        unified.addDownload(DownloadContext(UnifiedExtension.ID, tracks[0], 0, playlist), all)
        assertEquals(2, unified.listEditablePlaylists(null).size)
    }

    @Test
    fun `the playlists of a service are read-only`() = runBlocking {
        val foreign = with(UnifiedExtension) { Playlist("p", "P", isEditable = true).tag("one") } as Playlist
        assertFalse(foreign.isEditable)
        assertFailsWith<ClientException.NotSupported> { unified.deletePlaylist(foreign) }
        Unit
    }

    @Test
    fun `untagged items are refused`() {
        assertFailsWith<ClientException.NotSupported> { runBlocking { unified.loadTrack(Track("x", "x"), false) } }
    }
}
