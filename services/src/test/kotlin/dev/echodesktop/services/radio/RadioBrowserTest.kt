package dev.echodesktop.services.radio

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RadioBrowserTest {
    @TempDir lateinit var dir: File
    private val broken = MockWebServer()
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<RecordedRequest>()
    private val settings by lazy { KeyValueStore(File(dir, "radio.json")) }
    private val radio by lazy {
        RadioBrowser(OkHttpClient(), servers = listOf(broken, server).map { it.url("/").toString().trimEnd('/') }).apply { setSettings(settings) }
    }

    private fun station(id: String, tags: String = "", address: String = "https://radio.example/$id", more: String = "") =
        """{"stationuuid":"$id","name":" Station $id ","url_resolved":"$address","tags":"$tags","favicon":"","bitrate":128,"hls":0,"lastcheckok":1,"new_field":null$more}"""

    @BeforeEach fun start() {
        broken.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse(code = 503) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request
                val url = request.url
                return MockResponse(body = when {
                    url.encodedPath == "/json/countries" -> """[{"name":"Norway","iso_3166_1":"NO"},{"name":"France","iso_3166_1":"FR"},{"name":"France","iso_3166_1":"fr"},{"name":"","iso_3166_1":""}]"""
                    url.queryParameter("name") == "none" -> "[]"
                    url.queryParameter("name") == "bad" -> "<html>"
                    url.encodedPath == "/json/stations/search" -> {
                        val offset = url.queryParameter("offset")!!.toInt()
                        (offset until minOf(offset + 100, 130)).joinToString(",", "[", "]") { station("s$it") }
                    }
                    else -> "[${station("a", "Jazz, news")},${station("b", "jazz")},${station("c")},${station("d", "jazz", "file:///etc/passwd")}]"
                })
            }
        }
        broken.start()
        server.start()
    }

    @AfterEach fun stop() { broken.close(); server.close() }

    private fun Feed<Shelf>.all() = runBlocking { getPagedData(null).pagedData.loadAll() }
    private fun Shelf.track() = (this as Shelf.Item).media as Track

    @Test fun `countries come once, the chosen one first, from the server that answers`() = runBlocking<Unit> {
        settings.putString("default_country_code", "NO")
        val countries = assertIs<Shelf.Lists.Categories>(radio.loadHomeFeed().all().single())
        assertEquals(listOf("Norway", "France"), countries.list.map { it.title })
    }

    @Test fun `stations of a country are grouped by kind, without the unsafe addresses`() = runBlocking<Unit> {
        val country = assertIs<Shelf.Lists.Categories>(radio.loadHomeFeed().all().single()).list.first()
        val kinds = assertIs<Shelf.Lists.Categories>(country.feed!!.all().single()).list
        assertEquals(listOf("Jazz", "News", "Other stations"), kinds.map { it.title })
        assertEquals(listOf("a", "b"), kinds.first().feed!!.all().map { it.track().id })
        val request = asked.last().url
        assertEquals("/json/stations/bycountrycodeexact/FR", request.encodedPath)
        assertEquals("clicktrend" to "true", request.queryParameter("order") to request.queryParameter("reverse"))
        settings.putBoolean("show_categories", false)
        val reopened = assertIs<Shelf.Lists.Categories>(radio.loadHomeFeed().all().single()).list.first()
        assertEquals(listOf("Station a", "Station b", "Station c"), reopened.feed!!.all().map { it.track().title })
    }

    @Test fun `a search keeps its special characters and goes on past the first page`() = runBlocking<Unit> {
        val found = radio.loadSearchFeed(" Rock & Roll #1 ").all()
        assertEquals(130, found.size)
        assertEquals(listOf("Rock & Roll #1"), asked.map { it.url.queryParameter("name") }.distinct())
        assertTrue(radio.loadSearchFeed("none").all().isEmpty())
        assertTrue(radio.loadSearchFeed("  ").all().isEmpty())
        assertThrows<IOException> { radio.loadSearchFeed("bad").all() }
    }

    @Test fun `a favourite kept with the extension still plays`() = runBlocking<Unit> {
        val kept = Streamable.server("https://radio.example/live.m3u8", 0, "128 kbps", mapOf("hls" to "1"))
        val source = assertIs<Streamable.Media.Server>(radio.loadStreamableMedia(kept, false)).sources.single()
        assertEquals(Streamable.SourceType.HLS, assertIs<Streamable.Source.Http>(source).type)
        assertTrue(source.isLive)
        assertThrows<ClientException.NotSupported> { runBlocking { radio.loadStreamableMedia(Streamable.server("file:///x", 0), false) } }
    }

    @Test fun `settings open without a connection`() = runBlocking<Unit> {
        server.close()
        assertEquals(listOf("radio_browser_server", "station_order", "show_categories"), radio.getSettingItems().map { it.key })
    }
}
