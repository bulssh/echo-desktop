package dev.echodesktop.plex

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.models.User
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.Locale
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PlexExtensionTest {
    init {
        Locale.setDefault(Locale.ENGLISH)
    }

    private val fake = FakePlex()
    private val settings = MapSettings()
    private val ext = PlexExtension(plexTv = fake.url).apply { setSettings(settings) }

    @AfterEach
    fun stop() = fake.close()

    @Test
    fun `texts follow the French interface language`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRENCH)
            assertEquals("Compte Plex", ext.forms.first().label)
        } finally {
            Locale.setDefault(previous)
        }
        assertEquals("Plex account", ext.forms.first().label)
    }

    private fun signedIn(): PlexExtension = runBlocking {
        val users = ext.onLogin(PlexExtension.FORM_SERVER, mapOf("address" to fake.url, "token" to FakePlex.TOKEN))
        ext.setLoginUser(users.single())
        ext
    }

    @Test
    fun `signs in with a server address and token`() = runBlocking {
        val user = ext.onLogin(PlexExtension.FORM_SERVER, mapOf("address" to fake.url + "/", "token" to " ${FakePlex.TOKEN} ")).single()
        assertEquals("machine-1", user.id)
        assertEquals("Maison", user.name)
        assertEquals(FakePlex.TOKEN, user.extras[PlexAuth.EXTRA_TOKEN])
        assertEquals(fake.url, user.extras[PlexAuth.EXTRA_CONNECTIONS])
        // A stable random client identifier is created once.
        val id = settings.getString(PlexExtension.KEY_CLIENT_ID)
        assertNotNull(id)
        ext.onLogin(PlexExtension.FORM_SERVER, mapOf("address" to fake.url, "token" to FakePlex.TOKEN))
        assertEquals(id, settings.getString(PlexExtension.KEY_CLIENT_ID))
    }

    @Test
    fun `rejects a wrong token and invalid addresses`() = runBlocking {
        val wrong = assertFailsWith<IllegalStateException> {
            ext.onLogin(PlexExtension.FORM_SERVER, mapOf("address" to fake.url, "token" to "nope"))
        }
        assertContains(wrong.message.orEmpty(), "Token rejected")
        for (address in listOf("file:///etc/passwd", "javascript:alert(1)", "http://user:pass@host:32400", "", "http://", "http://h/?x=1")) {
            assertFailsWith<IllegalArgumentException>(address) {
                ext.onLogin(PlexExtension.FORM_SERVER, mapOf("address" to address, "token" to "t"))
            }
        }
        assertFailsWith<IllegalArgumentException> {
            ext.onLogin(PlexExtension.FORM_SERVER, mapOf("address" to fake.url, "token" to "x".repeat(10_000)))
        }
        Unit
    }

    @Test
    fun `signs in with a plex account and orders server addresses`() = runBlocking {
        val user = ext.onLogin(PlexExtension.FORM_ACCOUNT, mapOf("login" to "me@example.org", "password" to "secret", "code" to null)).single()
        assertEquals("machine-1", user.id)
        assertEquals(FakePlex.TOKEN, user.extras[PlexAuth.EXTRA_TOKEN])
        val connections = user.extras[PlexAuth.EXTRA_CONNECTIONS]!!.lines()
        assertEquals(listOf(fake.url, "http://127.0.0.1:1", "https://relay.example.invalid:8443"), connections)
        // The password is never kept.
        assertFalse(user.extras.values.any { "secret" in it })
        assertFalse(settings.getString("password") != null)

        val refused = assertFailsWith<IllegalStateException> {
            ext.onLogin(PlexExtension.FORM_ACCOUNT, mapOf("login" to "me@example.org", "password" to "bad"))
        }
        assertContains(refused.message.orEmpty(), "Plex rejected these credentials")
    }

    @Test
    fun `requires sign-in and reports expired tokens`() = runBlocking {
        assertFailsWith<ClientException.LoginRequired> { ext.loadHomeFeed() }
        ext.setLoginUser(User("machine-1", "Maison", extras = mapOf(PlexAuth.EXTRA_TOKEN to "expired", PlexAuth.EXTRA_CONNECTIONS to fake.url)))
        val error = assertFailsWith<ClientException.Unauthorized> { ext.loadSearchFeed("x").loadAll() }
        assertEquals("machine-1", error.userId)
    }

    @Test
    fun `falls back to the next server address`() = runBlocking {
        ext.setLoginUser(User("machine-1", "Maison", extras = mapOf(
            PlexAuth.EXTRA_TOKEN to FakePlex.TOKEN,
            PlexAuth.EXTRA_CONNECTIONS to "http://127.0.0.1:1\n${fake.url}\nnot a url",
        )))
        assertTrue(ext.loadHomeFeed().loadAll().isNotEmpty())
    }

    @Test
    fun `home feed shows music only`() = runBlocking {
        val shelves = signedIn().loadHomeFeed().loadAll()
        val titles = shelves.map { it.title }
        assertContains(titles, "Recently added")
        assertContains(titles, "Playlists")
        val playlists = shelves.first { it.title == "Playlists" } as Shelf.Lists.Items
        assertEquals(listOf("Soirée"), playlists.list.map { it.title })
        // Only the music library is queried.
        assertFalse(fake.calls.any { it.path.startsWith("/library/sections/2") })
    }

    @Test
    fun `library pages through every album`() = runBlocking {
        val feed = signedIn().loadLibraryFeed()
        assertEquals(listOf("albums", "artists", "tracks", "playlists"), feed.tabs.map { it.id })
        val albums = feed.getPagedData(feed.tabs[0]).pagedData.loadAll()
        assertEquals(FakePlex.ALBUMS, albums.size)
        assertEquals((1..FakePlex.ALBUMS).map { "Album $it" }, albums.map { it.title })
        assertEquals(3, fake.calls.count { it.path == "/library/sections/1/all" })
        val artists = feed.getPagedData(feed.tabs[1]).pagedData.loadAll()
        assertEquals(3, artists.size)
    }

    @Test
    fun `search keeps music results only`() = runBlocking {
        val shelves = signedIn().loadSearchFeed("titre").loadAll()
        val tracks = shelves.filterIsInstance<Shelf.Lists.Tracks>().single()
        assertEquals(listOf("100"), tracks.list.map { it.id })
        assertEquals(listOf("7"), shelves.filterIsInstance<Shelf.Lists.Items>().single().list.map { it.id })
        assertEquals("titre", fake.calls.last { it.path == "/hubs/search" }.query["query"])
        assertTrue(ext.loadSearchFeed("   ").loadAll().isEmpty())
    }

    @Test
    fun `plays the original file with the token in a header only`() = runBlocking {
        val track = signedIn().loadTrack(Track("100", ""), false)
        assertEquals("Titre 100 ✓", track.title)
        assertEquals("Artiste", track.artists.single().name)
        assertEquals("7", track.album?.id)
        val stream = track.servers.single()
        assertEquals("FLAC · 1411 kbps · 2 ch", stream.title)
        val media = assertIs<Streamable.Media.Server>(ext.loadStreamableMedia(stream, false))
        val source = assertIs<Streamable.Source.Http>(media.sources.single())
        assertEquals(fake.url + "/library/parts/100/1700000000/file.flac", source.request.url)
        assertEquals(FakePlex.TOKEN, source.request.headers["X-Plex-Token"])
        val cover = assertIs<ImageHolder.NetworkRequestImageHolder>(track.cover)
        assertFalse(FakePlex.TOKEN in cover.request.url)
        assertFailsWith<IllegalArgumentException> {
            ext.loadStreamableMedia(Streamable.server("http://evil.example/x", 0), false)
        }
        Unit
    }

    @Test
    fun `album tracks, likes and play reports`() = runBlocking {
        val ext = signedIn()
        assertEquals("Album 7", ext.loadAlbum(Album("7", "")).title)
        assertEquals(listOf("301", "302", "303"), ext.loadTracks(Album("7", "")).loadAll().map { it.id })
        ext.likeItem(Track("100", ""), true)
        val rate = fake.calls.last { it.path == "/:/rate" }
        assertEquals("PUT", rate.method)
        assertEquals("10", rate.query["rating"])
        assertEquals("100", rate.query["key"])
    }

    @Test
    fun `rejects ids that are not plex rating keys`() = runBlocking {
        val ext = signedIn()
        for (id in listOf("../../identity", "1/../../x", "", "1?x=2")) {
            assertFailsWith<IllegalArgumentException>(id) { ext.loadAlbum(Album(id, "")) }
        }
        Unit
    }

    @Test
    fun `malformed answers become errors, not crashes`() = runBlocking {
        signedIn()
        val server = PlexAuth.server(PlexHttp({ "test" }), User("m", "M", extras = mapOf(
            PlexAuth.EXTRA_TOKEN to FakePlex.TOKEN, PlexAuth.EXTRA_CONNECTIONS to fake.url,
        )))!!
        assertFailsWith<IOException> { server.get("/garbage/broken") }
        assertFailsWith<IOException> { server.get("/missing") }
        Unit
    }
}
