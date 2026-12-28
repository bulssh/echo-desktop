package dev.echodesktop.services.lyrics

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BetterLyricsTest {
    private val track = Track("private-id", "Song", artists = listOf(Artist("a", "Ann")), duration = 200_000)

    private fun search(body: String?, asked: MutableList<String> = mutableListOf()): List<Lyrics> = MockWebServer().use { server ->
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += "${request.url}"
                return MockResponse.Builder().code(if (body == null) 401 else 200).body(body.orEmpty()).build()
            }
        }
        server.start()
        runBlocking { BetterLyrics(OkHttpClient(), "${server.url("/")}".trimEnd('/')).searchTrackLyrics("music", track).loadAll() }
    }

    private fun answer(line: String) = buildJsonObject { put("ttml", JsonPrimitive("<tt>$line</tt>")) }.toString()

    @Test
    fun `words keep their times, and lines are enough when there is nothing better`() {
        val words = search(answer("""<p begin="1" end="3"><span begin="1" end="2">One</span> <span begin="2" end="3">two</span></p>""")).single()
        assertEquals(listOf("One ", "two"), assertIs<Lyrics.WordByWord>(words.lyrics).list.single().map { it.text })
        assertEquals("Better Lyrics", words.subtitle)
        val lines = search(answer("""<p begin="1" end="3">One two</p>""")).single()
        assertEquals("One two" to 1_000L, assertIs<Lyrics.Timed>(lines.lyrics).list.single().let { it.text to it.startTime })
    }

    @Test
    fun `a song refused without a key is an empty answer, and the track id stays here`() {
        val asked = mutableListOf<String>()
        assertTrue(search(null, asked).isEmpty())
        assertTrue(asked.isNotEmpty() && asked.none { "private-id" in it })
    }
}
