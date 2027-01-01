package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.LyricsExtension
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.clients.LyricsSearchClient
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsSearchTest {
    private open class ByTrack : LyricsClient {
        override suspend fun getSettingItems(): List<Setting> = emptyList()
        override fun setSettings(settings: Settings) {}
        override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> = listOf(Lyrics("t", track.title)).toFeed()
        override suspend fun loadLyrics(lyrics: Lyrics): Lyrics = when (lyrics.id) {
            "broken" -> error("server down")
            "empty" -> lyrics.copy(lyrics = Lyrics.Simple("  "))
            else -> lyrics.copy(lyrics = Lyrics.Timed(listOf(Lyrics.Item("words", 90_000, 95_000))))
        }
    }

    private class ByText : ByTrack(), LyricsSearchClient {
        override suspend fun searchLyrics(query: String): Feed<Lyrics> =
            if (query == "nothing") emptyList<Lyrics>().toFeed() else listOf("ok", "broken", "empty").map { Lyrics(it, query) }.toFeed()
    }

    private fun source(client: LyricsClient) = LyricsExtension(
        Metadata("x", "", ImportType.BuiltIn, ExtensionType.LYRICS, "l", "Source", "1", "", "test"), Injectable({ client }, emptyList()),
    )

    private fun search(client: LyricsClient, query: String) = runBlocking { LyricsSearch.search(source(client), "music", Track("t", "Song"), query) }

    @Test
    fun `the typed text is searched, and the track when the extension cannot or finds nothing`() {
        assertEquals("other words", search(ByText(), "other words").first().title)
        assertEquals("Song", search(ByText(), "nothing").single().title)
        assertEquals("Song", search(ByTrack(), "other words").single().title)
    }

    @Test
    fun `the only answer of a source is checked before it is shown`() {
        fun only(id: String) = search(object : ByTrack() {
            override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> = listOf(Lyrics(id, track.title)).toFeed()
        }, "q")
        assertEquals(1, only("ok").size)
        assertTrue(only("broken").isEmpty())
        assertTrue(only("empty").isEmpty())
    }

    @Test
    fun `a silent server is told apart from a song without lyrics`() {
        assertTrue(LyricsSearch.isNoAnswer(Exception("wrapped", java.net.SocketTimeoutException())))
        assertFalse(LyricsSearch.isNoAnswer(Exception("No lyrics found for this track")))
    }

    @Test
    fun `a chosen text is loaded, and a failure is reported`() = runBlocking {
        val (ok, broken, empty) = search(ByText(), "q")
        assertTrue(LyricsSearch.load(ok, 200_000).getOrThrow()!!.timed)
        assertFalse(LyricsSearch.load(ok, 30_000).getOrThrow()!!.timed)
        assertTrue(LyricsSearch.load(broken, null).isFailure)
        assertNull(LyricsSearch.load(empty, null).getOrThrow())
    }
}
