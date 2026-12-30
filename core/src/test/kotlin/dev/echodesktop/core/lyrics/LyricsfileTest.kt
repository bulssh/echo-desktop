package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsfileTest {
    private val file = """
        version: '1.0'
        metadata:
          title: Song
          duration_ms: 200000
        lines:
        - text: It's a line
          start_ms: 12000
          end_ms: 15500
          words:
          - text: 'It''s '
            start_ms: 12000
            end_ms: 12800
          - text: "a "
            start_ms: 12800
          - text: line
            start_ms: 14000
            end_ms: 15500
        - text: without words
          start_ms: 16000
          end_ms: 18000
        plain: |
          It's a line
          - text: not a line
    """.trimIndent()

    @Test
    fun `words are read with their times`() {
        val lines = Lyricsfile.parse(file)!!
        assertEquals(listOf("It's ", "a ", "line"), lines[0].map { it.text })
        assertEquals(listOf(12_800L, 14_000L, 15_500L), lines[0].map { it.endTime })
        assertEquals("without words", lines[1].single().text)
        assertEquals(2, lines.size)
    }

    @Test
    fun `the list may be indented, and the words come first`() {
        val lines = Lyricsfile.parse("lines:\n  - words:\n      - start_ms: 10\n        end_ms: 20\n        text: \"a: \\\"b\\\"\"\n    start_ms: 10\n    text: x\n")!!
        assertEquals("a: \"b\"", lines.single().single().text)
        assertEquals(20, lines.single().single().endTime)
    }

    @Test
    fun `a file without word times, or that is something else, gives nothing`() {
        assertNull(Lyricsfile.parse("lines:\n- text: a\n  start_ms: 1\n"))
        assertNull(Lyricsfile.parse("<html>"))
        assertNull(Lyricsfile.parse("lines:\n- text: a\n  start_ms: 1\n  words:\n  - text: |-\n      a\n    start_ms: 1\n"))
    }

    @Test
    fun `LRCLIB is asked for the song and its length only`() = runBlocking {
        val asked = mutableListOf<String>()
        val track = Track("private-id", "Été & co", artists = listOf(Artist("a", "Ann")))
        fun answer(sync: Boolean) = buildJsonObject { put("hasWordSync", JsonPrimitive(sync)); put("lyricsfile", JsonPrimitive(file)) }.toString()
        val found = LrclibWords { asked += it; answer(true) }.find(track, 200_400)!!
        assertEquals("https://lrclib.net/api/get?track_name=%C3%89t%C3%A9+%26+co&artist_name=Ann&duration=200", asked.single())
        assertEquals(listOf("It's a line", "without words"), found.lines.map { it.text })
        assertTrue(found.timed)
        assertNull(LrclibWords { url -> answer(false).takeIf { "/get?" in url } }.find(track, 200_400))
        assertNull(LrclibWords { null }.find(track, 200_400))
        assertNull(LrclibWords { error("not asked") }.find(Track("x", "No artist"), 200_400))
    }

    @Test
    fun `lrclib gives the times of the lines when it has none for the words, from a single question`() = runBlocking {
        var asked = 0
        val lrclib = LrclibWords { url -> if ("/v2/search" in url) "[]" else """{"hasWordSync":false,"syncedLyrics":"[00:01.00] One\n[00:03.00] Two","lyricsfile":null}""".also { asked++ } }
        val track = Track("t", "Port", artists = listOf(Artist("a", "Ann")))
        assertNull(lrclib.find(track, 200_400))
        assertEquals(listOf("One", "Two"), lrclib.lines(track, 200_400)!!.lines.map { it.text })
        assertEquals(1, asked)
        assertNull(LrclibWords { """{"syncedLyrics":null}""" }.lines(track, 200_400))
    }

    @Test
    fun `another entry of the same length is looked for when the first has no word times`() = runBlocking {
        fun entry(id: Int, seconds: Double, title: String = "Port", artist: String = "Ann", sync: Boolean = true, instrumental: Boolean = false) =
            """{"id":$id,"trackName":"$title","artistName":"$artist","duration":$seconds,"hasWordSync":$sync,"instrumental":$instrumental}"""
        val list = listOf(
            entry(1, 200.0), entry(2, 202.0), entry(3, 200.4), entry(4, 200.2, sync = false), entry(5, 200.2, instrumental = true),
            entry(6, 260.0), entry(7, 200.2, artist = "Someone Else"), entry(8, 200.2, title = "Entirely Different"),
        ).joinToString(",", "[", "]")
        val asked = mutableListOf<String>()
        val lrclib = LrclibWords { url ->
            asked += url.substringAfter("/api/")
            when {
                "/v2/search" in url -> list
                "/get?" in url -> """{"id":1,"hasWordSync":false}"""
                else -> buildJsonObject { put("hasWordSync", JsonPrimitive(true)); put("lyricsfile", JsonPrimitive(file)) }.toString()
            }
        }
        val track = Track("t", "Port (2011 Remaster)", artists = listOf(Artist("a", "Ann")))
        assertTrue(lrclib.find(track, 200_300)?.words != null)
        assertEquals(listOf("v2/search?track_name=Port&artist_name=Ann", "get/3"), asked.drop(1))
        asked.clear()
        // Those that do not suit are passed over, up to a limit.
        assertNull(lrclib.find(track, 200_300) { false })
        assertEquals(listOf("get/3", "get/2"), asked.filter { it.startsWith("get/") })
        asked.clear()
        assertNull(lrclib.find(track, null))
        assertEquals(1, asked.size)
    }

    @Test
    fun `the album is asked for too when the list of a well-known song is full`() = runBlocking {
        val entry = { id: Int, sync: Boolean -> """{"id":$id,"trackName":"Port","artistName":"Ann","duration":200.0,"hasWordSync":$sync,"instrumental":false}""" }
        fun lrclib(entries: Int, asked: MutableList<String>) = LrclibWords { url ->
            asked += url.substringAfter("/api/")
            when {
                "album_name" in url -> "[${entry(50, true)}]"
                "/v2/search" in url -> (1..entries).joinToString(",", "[", "]") { entry(it, false) }
                "/get?" in url -> null
                else -> buildJsonObject { put("hasWordSync", JsonPrimitive(true)); put("lyricsfile", JsonPrimitive(file)) }.toString()
            }
        }
        val track = Track("t", "Port", artists = listOf(Artist("a", "Ann")), album = Album("b", "Quays (Deluxe)"))
        val asked = mutableListOf<String>()
        assertTrue(lrclib(20, asked).find(track, 200_000)?.words != null)
        assertEquals(listOf("v2/search?track_name=Port&artist_name=Ann&album_name=Quays", "get/50"), asked.drop(2))
        asked.clear()
        assertNull(lrclib(3, asked).find(track, 200_000))
        assertEquals(2, asked.size)
    }
}
