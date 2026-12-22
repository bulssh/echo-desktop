package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.LyricsExtension
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LyricsFetcherTest {
    private class FakeLyrics(val answers: List<Lyrics.Lyric>) : LyricsClient {
        var asked: Track? = null
        override suspend fun getSettingItems(): List<Setting> = emptyList()
        override fun setSettings(settings: Settings) {}
        override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> {
            asked = track
            return answers.mapIndexed { i, _ -> Lyrics("$i", "answer $i") }.toFeed()
        }
        override suspend fun loadLyrics(lyrics: Lyrics) = lyrics.copy(lyrics = answers[lyrics.id.toInt()])
    }

    private fun source(client: LyricsClient, id: String = "lyrics") = LyricsExtension(
        Metadata("x", "", ImportType.BuiltIn, ExtensionType.LYRICS, id, id, "1", "", "test"), Injectable({ client }, emptyList()),
    )

    private fun timed(vararg starts: Long) = Lyrics.Timed(starts.map { Lyrics.Item("line at $it", it, it + 1_000) })

    private fun fetch(vararg clients: FakeLyrics, durationMs: Long? = 200_000) = runBlocking {
        LyricsFetcher.fetch(clients.mapIndexed { i, c -> source(c, "s$i") }, "music", Track("t", "Song"), wantTimed = true, durationMs = durationMs)
    }

    @Test
    fun `timings of a longer version are passed over for ones that fit`() {
        val sameSource = fetch(FakeLyrics(listOf(timed(10_000, 340_000), timed(8_000, 190_000))))!!
        assertEquals(listOf(8_000L, 190_000L), sameSource.lines.map { it.startTime })
        val nextSource = fetch(FakeLyrics(listOf(timed(10_000, 340_000))), FakeLyrics(listOf(timed(9_000, 180_000))))!!
        assertEquals("s1", nextSource.source)
    }

    @Test
    fun `text of another version is kept without its timings`() {
        val found = fetch(FakeLyrics(listOf(timed(10_000, 340_000))))!!
        assertFalse(found.timed)
        assertEquals(listOf("line at 10000", "line at 340000"), found.lines.map { it.text })
    }

    @Test
    fun `lyrics are kept when they end with the track or its duration is unknown`() {
        assertTrue(fetch(FakeLyrics(listOf(timed(10_000, 201_000))))!!.timed)
        assertTrue(fetch(FakeLyrics(listOf(timed(10_000, 340_000))), durationMs = null)!!.timed)
    }

    @Test
    fun `the duration known by the player is given to the extension`() {
        val client = FakeLyrics(listOf(timed(1_000)))
        fetch(client)
        assertEquals(200_000L, client.asked?.duration)
    }

    @Test
    fun `the other providers of BetterLyrics are asked only when the first answer does not fit`() = runBlocking {
        fun client(first: Lyrics.Lyric, asked: MutableList<String?>) = object : LyricsClient {
            override suspend fun getSettingItems(): List<Setting> = emptyList()
            override fun setSettings(settings: Settings) {}
            override suspend fun searchTrackLyrics(clientId: String, track: Track) =
                listOf(Lyrics("a", "a", extras = mapOf("query.mode" to "auto"))).toFeed()
            override suspend fun loadLyrics(lyrics: Lyrics): Lyrics {
                val mode = lyrics.extras["query.mode"].also { asked += it }
                if (mode == "qq") error("no lyrics")
                return lyrics.copy(lyrics = if (mode == "auto") first else timed(9_000, 180_000))
            }
        }
        val wrong = mutableListOf<String?>()
        val found = LyricsFetcher.fetch(listOf(source(client(timed(70_000, 260_000), wrong))), "music", Track("t", "Song"), true, 200_000)!!
        assertEquals(listOf(9_000L, 180_000L), found.lines.map { it.startTime })
        assertEquals(listOf<String?>("auto", "qq", "kugou"), wrong)
        val right = mutableListOf<String?>()
        LyricsFetcher.fetch(listOf(source(client(timed(10_000, 190_000), right))), "music", Track("t", "Song"), true, 200_000)
        assertEquals(listOf<String?>("auto"), right)
    }
}
