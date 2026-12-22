package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Media.Companion.toServerMedia
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UnifiedExtensionTest {
    private class Fake(val name: String) : ExtensionClient, HomeFeedClient, TrackClient {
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

    private fun ext(id: String) = MusicExtension(
        Metadata("x", "", ImportType.File, ExtensionType.MUSIC, id, id, "1", "", "t"),
        Injectable({ Fake(id) }, emptyList()),
    )

    private val unified = UnifiedExtension { listOf(ext("one"), ext("two")) }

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
    fun `untagged items are refused`() {
        assertFailsWith<ClientException.NotSupported> { runBlocking { unified.loadTrack(Track("x", "x"), false) } }
    }
}
