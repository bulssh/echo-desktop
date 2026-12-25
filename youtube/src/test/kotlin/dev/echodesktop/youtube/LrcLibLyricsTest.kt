package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LrcLibLyricsTest {
    private val track = Track("x", "A song (Official Video)", artists = listOf(Artist("a", "Someone")), duration = 200_000)

    private fun <T> answering(body: String, code: Int = 200, block: suspend (LrcLibLyrics, MockWebServer) -> T): T = MockWebServer().use { server ->
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
        server.start()
        runBlocking { block(LrcLibLyrics(OkHttpClient(), server.url("/")), server) }
    }

    @Test
    fun `synced lyrics of the closest length come first`() = answering(
        """[{"id":1,"trackName":"A song","artistName":"Someone","duration":200.0,"plainLyrics":"plain"},
            {"id":2,"trackName":"A song","artistName":"Someone","duration":320.0,"syncedLyrics":"[00:01.00] long"},
            {"id":3,"trackName":"A song","artistName":"Someone","duration":201.0,"syncedLyrics":"[00:01.50] right\n[00:04.00] next"},
            {"id":4,"trackName":"A song","instrumental":true,"duration":200.0}]""",
    ) { lyrics, server ->
        val found = lyrics.searchTrackLyrics("youtube", track).loadAll()
        assertEquals(listOf("3", "2", "1"), found.map { it.id })
        val lines = assertIs<Lyrics.Timed>(found.first().lyrics).list
        assertEquals(1_500L, lines.first().startTime)
        val asked = server.takeRequest().url
        assertEquals("A song", asked.queryParameter("track_name"))
        assertEquals("Someone", asked.queryParameter("artist_name"))
    }

    @Test
    fun `a server in trouble is reported`() {
        assertThrows<IOException> { answering("", 503) { lyrics, _ -> lyrics.searchLyrics("a song") } }
    }

    @Test
    fun `titles lose what videos add, and nothing else`() {
        assertEquals("Song", LrcLibLyrics.cleanTitle("Song [Official Music Video]"))
        assertEquals("Song (feat. Other)", LrcLibLyrics.cleanTitle("Song (feat. Other)"))
        assertEquals("Song (Live)", LrcLibLyrics.cleanTitle("Song (Live)"))
    }
}
