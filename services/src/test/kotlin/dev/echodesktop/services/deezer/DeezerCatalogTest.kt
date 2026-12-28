package dev.echodesktop.services.deezer

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Source.Companion.toSource
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeezerCatalogTest {
    private val answers = mutableMapOf<String, String>()
    private val asked = mutableListOf<String>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += "${request.url.encodedPath}?${request.url.query}"
                val index = request.url.queryParameter("index").orEmpty().takeIf { it.isNotEmpty() && it != "0" }?.let { "#$it" }.orEmpty()
                val body = answers[request.url.encodedPath + index] ?: """{"error":{"type":"DataException","message":"no data","code":800}}"""
                return MockResponse.Builder().body(body).build()
            }
        }
        start()
    }
    private val wanted = mutableListOf<Track>()
    private val found = Streamable.Media.Server(listOf("https://sound.example/1".toSource()), merged = false)
    private var sound: Streamable.Media.Server? = found
    private val deezer = DeezerCatalog(OkHttpClient(), { wanted += it; sound }, server = server.url("/"))

    private val artist = """{"id":27,"name":"The Band","picture_xl":"https://img.example/a.jpg"}"""
    private fun track(id: Int, more: String = "") = """{"id":$id,"title":"Song $id","duration":200,"artist":$artist$more}"""

    @AfterEach
    fun stop() = server.close()

    @Test
    fun `an album gives its tracks with its cover, page after page`() = runTest {
        answers["/album/5"] = """{"id":5,"title":"Disc","cover_xl":"https://img.example/c.jpg","artist":$artist,"nb_tracks":2,"release_date":"2001-03-07","record_type":"ep"}"""
        answers["/album/5/tracks"] = """{"data":[${track(1, ""","track_position":1,"disk_number":1""")}],"next":"more"}"""
        answers["/album/5/tracks#50"] = """{"data":[${track(2)}]}"""
        val album = deezer.loadAlbum(Album("5", ""))
        assertEquals(listOf("Disc", "The Band"), listOf(album.title, album.artists.single().name))
        assertEquals(listOf(2001, 3, 7), album.releaseDate?.let { listOf(it.year, it.month, it.day) })
        val tracks = deezer.loadTracks(album).loadAll()
        assertEquals(listOf("1", "2"), tracks.map { it.id })
        assertTrue(tracks.all { it.cover == album.cover && it.album == album && it.duration == 200_000L })
    }

    @Test
    fun `a search shows each kind it finds, and one that fails is left out`() = runTest {
        answers["/search/track"] = """{"data":[${track(1)}]}"""
        answers["/search/artist"] = """{"data":[$artist]}"""
        answers["/search/playlist"] = """{"data":[]}"""
        val feed = deezer.loadSearchFeed(" a & b ")
        assertEquals(listOf("all", "track", "album", "artist", "playlist"), feed.tabs.map { it.id })
        assertEquals(listOf("track", "artist"), feed.getPagedData(feed.tabs.first()).pagedData.loadAll().map { it.id })
        assertTrue(asked.any { "q=a & b&" in it })
    }

    @Test
    fun `an artist shows the most played tracks first, then what Deezer has`() = runTest {
        answers["/artist/27/top"] = """{"data":[${track(1)},${track(2)}]}"""
        answers["/artist/27/albums"] = """{"data":[{"id":5,"title":"Disc"}]}"""
        val shelves = deezer.loadFeed(Artist("27", "The Band")).loadAll()
        assertEquals(listOf("top", "albums"), shelves.map { it.id })
        assertEquals(2, (shelves.first() as Shelf.Lists.Tracks).list.size)
    }

    @Test
    fun `the sound is looked for with the title, the artists and the length`() = runTest {
        answers["/track/9"] = track(9, ""","contributors":[$artist,{"id":28,"name":"Guest"}],"isrc":"X"""")
        val loaded = deezer.loadTrack(Track("9", "Song 9"), false)
        assertEquals(found, deezer.loadStreamableMedia(loaded.streamables.single(), false))
        assertEquals(Triple("Song 9", listOf("The Band", "Guest"), 200_000L), wanted.single().let { Triple(it.title, it.artists.map { a -> a.name }, it.duration) })
        // A track of a list already says it all: nothing more is asked.
        val before = asked.size
        deezer.loadTrack(loaded, false)
        assertEquals(before, asked.size)
        sound = null
        assertThrows<ClientException.NotSupported> { deezer.loadStreamableMedia(loaded.streamables.single(), false) }
    }

    @Test
    fun `a public profile gives its playlists, the favourites under a name of their own`() = runTest {
        answers["/user/12/playlists"] = """{"data":[{"id":1,"title":"Loved Tracks","is_loved_track":true},{"id":2,"title":"Mine"}]}"""
        val shelf = deezer.library("12").single() as Shelf.Lists.Items
        assertEquals(listOf("Favourite tracks on Deezer", "Mine"), shelf.list.map { it.title })
    }

    @Test
    fun `the number of a profile is read alone or in its address`() {
        assertEquals("123", DeezerCatalog.profileId(" 123 "))
        assertEquals("123", DeezerCatalog.profileId("https://www.deezer.com/fr/profile/123"))
        assertEquals("123", DeezerCatalog.profileId("https://www.deezer.com/profile/123/loved?x=1"))
        assertNull(DeezerCatalog.profileId("https://www.deezer.com/fr/album/123"))
        assertNull(DeezerCatalog.profileId("someone"))
    }

    @Test
    fun `a refusal is an error, a quota is waited for, and a strange id is not asked`() = runTest {
        assertThrows<IOException> { deezer.loadPlaylist(Playlist("1", "", isEditable = false)) }
        assertThrows<ClientException.NotSupported> { deezer.loadArtist(Artist("../user/me", "")) }
        assertEquals(1, asked.size)
        answers["/playlist/1"] = """{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}"""
        assertThrows<IOException> { deezer.loadPlaylist(Playlist("1", "", isEditable = false)) }
        assertEquals(4, asked.size)
    }
}
