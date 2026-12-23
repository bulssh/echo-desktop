package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.models.Album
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
    private var installed = listOf("one", "two")

    private fun ext(id: String) = MusicExtension(
        Metadata("x", "", ImportType.File, ExtensionType.MUSIC, id, id, "1", "", "t"),
        Injectable({ fakes.getValue(id) }, emptyList()),
    )

    private val unified by lazy { start() }

    /** The extension as after a start of the application. */
    private fun start() = UnifiedExtension(PlaylistStore(dir, key = UnifiedExtension::trackKey)) { installed.map(::ext) }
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
        val shown = library.getPagedData(library.tabs.first()).pagedData.loadAll().map { (it as Shelf.Item).media as Playlist }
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
