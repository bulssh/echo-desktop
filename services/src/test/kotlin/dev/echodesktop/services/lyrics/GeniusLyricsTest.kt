package dev.echodesktop.services.lyrics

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
import kotlin.test.assertNull

class GeniusLyricsTest {
    private val found = """{"meta":{"status":200},"response":{"sections":[{"type":"song","hits":[
        {"type":"song","result":{"title":"Song","artist_names":"Ann (Ft. Bob)","path":"/Ann-song-lyrics","instrumental":false}},
        {"type":"song","result":{"title":"Song","artist_names":"Eve","path":"//elsewhere.example/x-lyrics","instrumental":false}},
        {"type":"song","result":{"title":"Song (Instrumental)","artist_names":"Ann","path":"/Ann-song-instrumental-lyrics","instrumental":true}}]}]}}"""
    private val page = """<html><body><div data-lyrics-container="true"><div data-exclude-from-selection="true">12 Contributors</div>[Verse 1]<br/>First <a href="/1"><span>line<br/>second</span></a> line<br/></div>
        <div>An advert</div><div data-lyrics-container="true">[Chorus]<br/>Don&#x27;t stop</div></body></html>"""

    private fun <T> answering(vararg bodies: String, code: Int = 200, block: suspend (GeniusLyrics, MockWebServer) -> T): T = MockWebServer().use { server ->
        bodies.forEach { server.enqueue(MockResponse.Builder().code(code).body(it).build()) }
        server.start()
        runBlocking { block(GeniusLyrics(OkHttpClient(), server = server.url("/")), server) }
    }

    @Test
    fun `a song is found, then read on its page`() = answering(found, page) { genius, server ->
        val lyrics = genius.searchTrackLyrics("music", Track("t", "Song (Official Video)", artists = listOf(Artist("a", "Ann")))).loadAll().single()
        assertEquals("Song Ann", server.takeRequest().url.queryParameter("q"))
        assertEquals("Song" to "Ann (Ft. Bob)", lyrics.title to lyrics.subtitle)
        val text = assertIs<Lyrics.Simple>(genius.loadLyrics(lyrics).lyrics).text
        assertEquals("/Ann-song-lyrics", server.takeRequest().url.encodedPath)
        assertEquals("[Verse 1]\nFirst line\nsecond line\n\n[Chorus]\nDon't stop", text)
        assertEquals("First line\nsecond line\n\nDon't stop", GeniusLyrics.text(page, withoutSections = true))
    }

    @Test
    fun `a page without lyrics gives none, and an id that is not a song is not opened`() = answering("<html></html>") { genius, server ->
        assertNull(genius.loadLyrics(Lyrics("/Ann-song-lyrics", "Song")).lyrics)
        assertNull(genius.loadLyrics(Lyrics("https://elsewhere.example/a-lyrics", "Song")).lyrics)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a refusal is reported`() {
        assertThrows<IOException> { answering("", code = 403) { genius, _ -> genius.searchLyrics("song") } }
    }
}
