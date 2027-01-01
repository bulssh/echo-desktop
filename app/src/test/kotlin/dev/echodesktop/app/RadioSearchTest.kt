package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.I18n
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RadioSearchTest {
    private class Radio(val name: String, val country: String, vararg val tags: String)

    private val radios = listOf(
        Radio("Harbour Jazz", "DE", "jazz", "smooth jazz"), Radio("Blue Tram", "FR", "jazz", "blues"), Radio("France Lantern", "FR", "news"),
        Radio("Rock & Paper", "FR", "rock"), Radio("Night Ferry", "US", "rock"),
    )
    private val countries = listOf("DE" to "Germany", "FR" to "France", "US" to "The United States Of America").map { (code, name) -> Shelf.Category(code, name) }
    private val server = MockWebServer()
    @Volatile private var broken = false

    /** The parts of the real service that are asked. */
    @BeforeEach
    fun start() {
        I18n.select("en")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (broken) return MockResponse.Builder().code(502).build()
                val url = request.url
                fun wanted(name: String) = url.queryParameter(name)
                val body = if (url.pathSegments[1] == "tags") {
                    radios.flatMap { it.tags.asList() }.distinct().filter { url.pathSegments.last() in it }.joinToString(",", "[", "]") { """{"name":"$it","stationcount":1}""" }
                } else radios.filter { r ->
                    wanted("name")?.let { r.name.contains(it, true) } != false && wanted("countrycode")?.let { r.country == it } != false &&
                        wanted("tag")?.let { tag -> if (wanted("tagExact") == "true") tag in r.tags else r.tags.any { tag in it } } != false
                }.joinToString(",", "[", "]") { """{"stationuuid":"${it.name}","name":"${it.name}","url_resolved":"https://example.invalid/${it.name.filter(Char::isLetter)}","favicon":"","tags":"${it.tags.joinToString(",")}","bitrate":128,"hls":0,"votes":3}""" }
                return MockResponse.Builder().body(body).build()
            }
        }
        server.start()
    }

    @AfterEach
    fun stop() {
        server.close()
        I18n.select("en")
    }

    private fun find(query: String) = runBlocking { RadioSearch(OkHttpClient(), listOf(server.url("/").toString())).find(query, countries) }

    private fun shown(shelves: List<Shelf>): Map<String, List<String>> = shelves.associate { shelf ->
        when (shelf) {
            is Shelf.Lists.Categories -> shelf.id to shelf.list.map { it.title }
            is Shelf.Lists.Tracks -> shelf.id to shelf.list.map { it.title }
            else -> error("unexpected")
        }
    }

    @Test
    fun `a style gives its categories and its stations, whatever their names`() {
        assertEquals(mapOf("categories" to listOf("Jazz", "Smooth Jazz"), "stations" to listOf("Harbour Jazz", "Blue Tram")), shown(find("jazz")))
    }

    @Test
    fun `a country gives itself and its stations, those named after it first`() {
        assertEquals(mapOf("countries" to listOf("France"), "stations" to listOf("France Lantern", "Blue Tram", "Rock & Paper")), shown(find("france")))
    }

    @Test
    fun `a style and a country together, in any order`() {
        val expected = mapOf("countries" to listOf("France"), "categories" to listOf("Rock · France"), "stations" to listOf("Rock & Paper"))
        assertEquals(expected, shown(find("rock france")))
        assertEquals(expected, shown(find("France Rock")))
        // The page of this category has the stations of the country only.
        val category = find("rock france").filterIsInstance<Shelf.Lists.Categories>().last().list.single()
        val page = runBlocking { category.feed!!.pagedDataOfFirst().loadPage(null).data }
        assertEquals(listOf("Rock & Paper"), page.map { ((it as Shelf.Item).media as Track).title })
    }

    @Test
    fun `a country is known by its name in the language of the interface`() {
        assertEquals(listOf("The United States Of America"), shown(find("united states"))["countries"])
        I18n.select("fr")
        assertEquals(listOf("Germany"), shown(find("allemagne"))["countries"])
        assertEquals(listOf("Night Ferry"), shown(find("rock etats unis"))["stations"])
    }

    @Test
    fun `the name of a station is found, signs included`() {
        assertEquals(mapOf("stations" to listOf("Rock & Paper")), shown(find("k & p")))
        val station = find("harbour").filterIsInstance<Shelf.Lists.Tracks>().single().list.single()
        assertEquals("https://example.invalid/HarbourJazz", station.streamables.single().id)
        assertEquals("0", station.streamables.single().extras["hls"])
    }

    @Test
    fun `a station called by its name comes before the countries and the categories`() {
        assertEquals(listOf("stations", "countries"), shown(find("france lantern")).keys.toList())
        assertEquals(listOf("categories", "stations"), shown(find("jazz")).keys.toList())
    }

    @Test
    fun `a service out of reach is an error, not an empty answer`() {
        broken = true
        assertFailsWith<IOException> { find("jazz") }
    }
}
