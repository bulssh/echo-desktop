package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YoutubeMusicTest {
    private fun track(n: Int) = Track("video%06d".format(n), "Track $n", artists = listOf(Artist(CHANNEL, "Someone")))

    private inner class Fake : YoutubeCatalog {
        var streamCalls = 0
        var failing = emptySet<SearchKind>()
        var trendingFails = false

        private fun pages(from: Int, last: Int): CatalogPage<Track> =
            CatalogPage((from until from + 10).map(::track), if (from + 10 > last) null else ({ pages(from + 10, last) }))

        override fun search(query: String, kind: SearchKind): CatalogPage<EchoMediaItem> {
            if (kind in failing) throw IOException("refused")
            return if (kind == SearchKind.Albums) CatalogPage(listOf(Album(LIST, "An album"))) else pages(1, 30)
        }
        override fun suggestions(query: String) = listOf("$query one")
        override fun trending() = if (trendingFails) throw IOException("refused") else pages(1, 10)
        override fun list(id: String) = ListPage("Album - Real title", "https://i/c.jpg", "Someone - Topic", null, 30, pages(1, if (id.startsWith("RD")) 100_000 else 30))
        override fun artist(id: String) = ArtistPage("Someone", null, null, null, listOf(ArtistSection("albums") { throw IOException("refused") }, ArtistSection("videos") { pages(1, 10) }))
        override fun stream(videoId: String): StreamPage {
            streamCalls++
            return StreamPage(track(1).copy(duration = 1000), listOf(Streamable.Source.Http(NetworkRequest("https://v/$streamCalls"), quality = 130, title = "OPUS")))
        }
    }

    private val fake = Fake()
    private val music = YoutubeMusic(fake)

    @Test
    fun `a list is read page by page and in order`() = runBlocking {
        val tracks = music.loadTracks(Album(LIST, "x")).loadAll()
        assertEquals((1..30).map { "Track $it" }, tracks.map { it.title })
        assertEquals((1L..30L).toList(), tracks.map { it.albumOrderNumber })
    }

    @Test
    fun `one refused kind does not empty the search`() = runBlocking {
        fake.failing = setOf(SearchKind.Videos)
        val shelves = music.loadSearchFeed("q").pagedDataOfFirst().loadAll()
        assertEquals(listOf("Songs", "Albums", "Artists", "Playlists"), shelves.map { it.id })
        assertEquals(30, (shelves.first() as Shelf.Lists.Tracks).more!!.loadAll().size)
    }

    @Test
    fun `a search refused as a whole says why`() {
        fake.failing = SearchKind.entries.toSet()
        assertThrows<IOException> { runBlocking { music.loadSearchFeed("q").pagedDataOfFirst().loadAll() } }
    }

    @Test
    fun `home offers mixes of the likes, even without trending music`() = runBlocking {
        fake.trendingFails = true
        fake.failing = setOf(SearchKind.Playlists)
        val shelves = YoutubeMusic(fake, liked = { listOf(track(7)) }).loadHomeFeed().loadAll()
        assertEquals("RDAMVMvideo000007", (shelves.single() as Shelf.Lists.Items).list.single().id)
        assertThrows<IOException> { runBlocking { music.loadHomeFeed() } }
        Unit
    }

    @Test
    fun `playing a track asks YouTube once, and again only for new addresses`() = runBlocking {
        val loaded = music.loadTrack(track(1), false)
        val first = assertIs<Streamable.Media.Server>(music.loadStreamableMedia(loaded.servers.single(), false))
        assertEquals(1, fake.streamCalls)
        assertEquals("https://v/1", first.sources.single().id)
        val again = assertIs<Streamable.Media.Server>(music.loadStreamableMedia(loaded.servers.single(), false))
        assertEquals("https://v/2", again.sources.single().id)
    }

    @Test
    fun `an endless mix is bounded`() = runBlocking {
        val mix = music.radio(track(3), null)
        assertEquals("RDAMVMvideo000003", mix.id)
        assertEquals(40, music.loadTracks(mix).loadAll().size)
    }

    @Test
    fun `an artist shows songs and the sections that answer`() = runBlocking {
        assertEquals(listOf("songs", "videos"), music.loadFeed(Artist(CHANNEL, "Someone")).loadAll().map { it.id })
    }

    @Test
    fun `ids that are not of YouTube never reach an address`() {
        assertThrows<ClientException> { runBlocking { music.loadTrack(Track("../../x?list=1", "x"), false) } }
        assertThrows<ClientException> { runBlocking { music.loadTracks(Album("a&b=c&list=12345", "x")) } }
        assertThrows<ClientException> { runBlocking { music.loadArtist(Artist("", "x")) } }
    }

    @Test
    fun `addresses of YouTube are understood`() {
        assertEquals("dQw4w9WgXcQ", NewPipeCatalog.videoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDx"))
        assertEquals("dQw4w9WgXcQ", NewPipeCatalog.videoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(LIST, NewPipeCatalog.listId("https://music.youtube.com/playlist?list=$LIST"))
        assertEquals(CHANNEL, NewPipeCatalog.channelId("https://www.youtube.com/channel/$CHANNEL"))
        assertNull(NewPipeCatalog.channelId("https://www.youtube.com/@name"))
        assertEquals("Someone", NewPipeCatalog.artistName("Someone - Topic"))
        assertTrue(NewPipeCatalog.sharp("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj").contains("=w544-h544-l90"))
        assertTrue((NewPipeCatalog.image("https://i/x.jpg") as ImageHolder).crop)
    }

    private companion object {
        const val LIST = "OLAK5uy_abcdefghijk"
        const val CHANNEL = "UCabcdefghijklmnopqrstuv"
    }
}
