package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.LyricsExtension
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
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
    private class FakeLyrics(val answers: List<Lyrics.Lyric>, val names: List<String> = emptyList()) : LyricsClient {
        var asked: Track? = null
        override suspend fun getSettingItems(): List<Setting> = emptyList()
        override fun setSettings(settings: Settings) {}
        override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> {
            asked = track
            return answers.mapIndexed { i, _ -> Lyrics("$i", names.getOrElse(i) { "Song" }, "Singer") }.toFeed()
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
    fun `plain text of the track is preferred to the text of a longer version, and names its own source`() {
        val found = fetch(FakeLyrics(listOf(timed(10_000, 340_000))), FakeLyrics(listOf(Lyrics.Simple("right text"))))!!
        assertEquals("s1", found.source)
        assertEquals(listOf("right text"), found.lines.map { it.text })
    }

    @Test
    fun `a text far too long to be sung is refused, and the next answers are looked at`() {
        val play = Lyrics.Simple(List(1_456) { "A line of dialogue from a long play" }.joinToString("\n"))
        val song = Lyrics.Simple("right text")
        assertEquals(null, fetch(FakeLyrics(listOf(play))))
        assertEquals(null, fetch(FakeLyrics(listOf(play)), durationMs = null))
        assertEquals("right text", fetch(FakeLyrics(listOf(play, song)))!!.lines.single().text)
        assertEquals("s1", fetch(FakeLyrics(listOf(play)), FakeLyrics(listOf(song)))!!.source)
    }

    @Test
    fun `answers about another song are never loaded nor shown`() {
        val other = Lyrics.Simple("words of another song")
        assertEquals(null, fetch(FakeLyrics(listOf(other), listOf("Something Else"))))
        val late = FakeLyrics(listOf(other, other, other, Lyrics.Simple("right text")), listOf("One", "Two", "Three", "Song"))
        assertEquals("right text", fetch(late)!!.lines.single().text)
    }

    @Test
    fun `the same title by another artist is kept only when synced and nothing better is found`() {
        val track = Track("t", "Song", artists = listOf(Artist("a", "The Lanterns")))
        fun find(vararg clients: FakeLyrics) = runBlocking { LyricsFetcher.fetch(clients.mapIndexed { i, c -> source(c, "s$i") }, "music", track, true, 200_000) }
        assertEquals(null, find(FakeLyrics(listOf(Lyrics.Simple("text")))))
        assertTrue(find(FakeLyrics(listOf(timed(1_000))))!!.timed)
    }

    @Test
    fun `dense lyrics of a fast song are kept`() {
        val rap = Lyrics.Simple(List(150) { "a".repeat(53) }.joinToString("\n")) // About 8000 characters in six minutes.
        assertEquals(150, fetch(FakeLyrics(listOf(rap)), durationMs = 364_000)!!.lines.size)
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
    fun `the search is made again without the album only when the first answer does not fit`() = runBlocking {
        fun client(withAlbum: Lyrics.Lyric, albums: MutableList<String?>) = object : LyricsClient {
            override suspend fun getSettingItems(): List<Setting> = emptyList()
            override fun setSettings(settings: Settings) {}
            override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> {
                albums += track.album?.title
                return listOf(Lyrics("a", "Song", lyrics = if (track.album != null) withAlbum else timed(9_000, 180_000))).toFeed()
            }
            override suspend fun loadLyrics(lyrics: Lyrics) = lyrics
        }
        val track = Track("t", "Song", album = Album("al", "Long versions"))
        val wrong = mutableListOf<String?>()
        val found = LyricsFetcher.fetch(listOf(source(client(timed(70_000, 260_000), wrong))), "music", track, true, 200_000)!!
        assertEquals(listOf(9_000L, 180_000L), found.lines.map { it.startTime })
        assertEquals(listOf("Long versions", null), wrong)
        val right = mutableListOf<String?>()
        LyricsFetcher.fetch(listOf(source(client(timed(10_000, 190_000), right))), "music", track, true, 200_000)
        assertEquals(listOf<String?>("Long versions"), right)
    }

    @Test
    fun `the search is made again without the album when nothing is found with it`() = runBlocking {
        val client = object : LyricsClient {
            override suspend fun getSettingItems(): List<Setting> = emptyList()
            override fun setSettings(settings: Settings) {}
            override suspend fun searchTrackLyrics(clientId: String, track: Track) = listOf(Lyrics(track.album?.title ?: "none", "Song")).toFeed()
            override suspend fun loadLyrics(lyrics: Lyrics) =
                if (lyrics.id == "none") lyrics.copy(lyrics = timed(9_000, 180_000)) else error("no synced lyrics")
        }
        val track = Track("t", "Song", album = Album("al", "Album"))
        assertTrue(LyricsFetcher.fetch(listOf(source(client)), "music", track, true, 200_000)!!.timed)
    }

    @Test
    fun `plain lyrics are not asked for again to the same extension`() {
        val client = object : LyricsClient {
            var loads = 0
            override suspend fun getSettingItems(): List<Setting> = emptyList()
            override fun setSettings(settings: Settings) {}
            override suspend fun searchTrackLyrics(clientId: String, track: Track) = List(3) { Lyrics("$it", "Song") }.toFeed()
            override suspend fun loadLyrics(lyrics: Lyrics) = lyrics.copy(lyrics = Lyrics.Simple("text")).also { loads++ }
        }
        val track = Track("t", "Song", album = Album("al", "Album"))
        assertFalse(runBlocking { LyricsFetcher.fetch(listOf(source(client)), "music", track, true, 200_000) }!!.timed)
        assertEquals(1, client.loads)
    }

    private fun sung(vararg starts: Long) = Lyrics.WordByWord(
        starts.map { listOf(Lyrics.Item("line ", it, it + 200), Lyrics.Item("at $it", it + 200, it + 1_000)) },
    )

    private fun words(found: FoundLyrics?, vararg clients: FakeLyrics, service: WordSource? = null) = runBlocking {
        LyricsFetcher.improve(found!!, clients.mapIndexed { i, c -> source(c, "s$i") }, listOfNotNull(service), "music", Track("t", "Song"), 200_000)
    }

    private class Service(val answer: () -> FoundLyrics?) : WordSource {
        override val name = "service"
        override suspend fun find(track: Track, durationMs: Long?, suits: (FoundLyrics) -> Boolean) = answer()
    }

    @Test
    fun `word times come from a service or from another extension`() {
        val lines = FakeLyrics(listOf(timed(1_000, 2_000)))
        val found = fetch(lines)
        assertEquals("s1", words(found, lines, FakeLyrics(listOf(sung(1_000, 2_000))))?.source)
        val service = Service { FoundLyrics("service", sung(1_000).toLines(), sung(1_000).toWords()) }
        assertEquals("service", words(found, lines, service = service)?.source)
        assertEquals(null, words(found, lines, service = Service { error("offline") }))
        assertEquals(null, words(fetch(FakeLyrics(listOf(sung(1_000)))), service = Service { error("not asked") }))
    }

    @Test
    fun `the services are compared, and the next is asked only when words are missing`() = runBlocking {
        val found = fetch(FakeLyrics(listOf(timed(1_000, 2_000))))!!
        val whole = sung(1_000, 2_000)
        val partial = whole.toWords()!!.mapIndexed { i, line -> if (i == 0) line else listOf(Lyrics.Item("line at 2000", 2_000, 3_000)) }
        fun service(called: String, words: List<List<Lyrics.Item>>) = object : WordSource {
            override val name = called
            override suspend fun find(track: Track, durationMs: Long?, suits: (FoundLyrics) -> Boolean) = FoundLyrics(called, whole.toLines(), words)
        }
        suspend fun best(vararg services: WordSource) = LyricsFetcher.improve(found, emptyList(), services.toList(), "music", Track("t", "Song"), 200_000)?.source
        val refused = Service { error("not asked") }
        assertEquals("whole", best(service("partial", partial), service("whole", whole.toWords()!!), refused))
        assertEquals("partial", best(service("partial", partial), refused))
    }

    @Test
    fun `word times of another version of the song are refused`() {
        val lines = FakeLyrics(listOf(timed(1_000, 2_000, 3_000)))
        val late = sung(1_000, 2_000, 3_000).toWords()!!.map { line -> line.map { it.copy(startTime = it.startTime + 9_000, endTime = it.endTime + 9_000) } }
        val other = Lyrics.WordByWord(late)
        assertEquals(null, words(fetch(lines), lines, service = Service { FoundLyrics("service", other.toLines(), other.toWords()) }))
    }

    private val rightText = """
        [Couplet 1]
        La nuit tombe sur le port et je compte les bateaux
        Tu n'es pas là mais ta voix revient avec le vent
        Je marche dans la ville où les lampes sont des étoiles
        Et tout ce que je sais c'est que la mer nous attend
    """.trimIndent()
    private val otherText = """
        We drove all night to find the edge of the morning
        And nobody told me that the road would be this long
        So turn the radio up and sing it like a warning
        I was looking for a home inside a borrowed song
    """.trimIndent()
    private val russianText = """
        Мы шли по улице и видели огни большого города
        Никто не знал куда ведёт дорога эта длинная
        Я говорил тебе что утро будет очень холодным
        И ветер пел над крышами про лето и про зиму
    """.trimIndent()

    private fun synced(text: String) = Lyrics.Timed(text.lines().filterNot { it.startsWith("[") }.mapIndexed { i, line -> Lyrics.Item(line.uppercase() + "!", i * 5_000L, i * 5_000L + 4_000) })

    /** An extension that writes [subtitle] under its answer: the artist, or its own name. */
    private class Named(val answer: Lyrics.Lyric, val subtitle: String) : LyricsClient {
        var searches = 0
        override suspend fun getSettingItems(): List<Setting> = emptyList()
        override fun setSettings(settings: Settings) {}
        override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> = listOf(Lyrics("0", track.title, subtitle)).toFeed().also { searches++ }
        override suspend fun loadLyrics(lyrics: Lyrics) = lyrics.copy(lyrics = answer)
    }

    private fun shown(first: Lyrics.Lyric, second: Named, service: WordSource? = null): FoundLyrics = runBlocking {
        val track = Track("t", "Port", artists = listOf(Artist("a", "Marin")))
        val sources = listOf(source(Named(first, "blind"), "blind"), source(second, "exact"))
        val found = LyricsFetcher.fetch(sources, "music", track, true, 200_000)!!
        assertEquals("blind", found.source)
        LyricsFetcher.improve(found, sources, listOfNotNull(service), "music", track, 200_000) ?: found
    }

    @Test
    fun `lyrics of another song with the same title give way to those of the right artist`() {
        for (wrong in listOf(otherText, russianText)) {
            val exact = Named(Lyrics.Simple(rightText), "Marin (FRA)")
            val found = shown(synced(wrong), exact)
            assertEquals("exact", found.source)
            assertEquals(1, exact.searches, "one question is enough")
        }
    }

    @Test
    fun `the right words in time are preferred to the right words alone`() {
        val service = object : WordSource {
            override val name = "service"
            override suspend fun find(track: Track, durationMs: Long?, suits: (FoundLyrics) -> Boolean): FoundLyrics? = null
            override suspend fun lines(track: Track, durationMs: Long?) = FoundLyrics(name, synced(rightText).toLines())
        }
        val found = shown(synced(otherText), Named(Lyrics.Simple(rightText), "Marin"), service)
        assertEquals("service", found.source)
        assertTrue(found.timed)
        // No extension names the artist: a service asked for this very artist is enough.
        assertEquals("service", shown(synced(otherText), Named(Lyrics.Simple(rightText), "exact"), service).source)
    }

    @Test
    fun `a text without times takes those of a service for the same song only`() {
        val plain = FoundLyrics("Texts", rightText.lines().map { Lyrics.Item(it, -1, -1) }, sure = true)
        fun service(words: String?, lines: String?) = object : WordSource {
            override val name = "service"
            private fun found(text: String, withWords: Boolean) = synced(text).toLines().let { all -> FoundLyrics(name, all, if (withWords) all.map { listOf(it) } else null) }
            override suspend fun find(track: Track, durationMs: Long?, suits: (FoundLyrics) -> Boolean) = words?.let { found(it, true) }
            override suspend fun lines(track: Track, durationMs: Long?) = lines?.let { found(it, false) }
        }
        assertTrue(words(plain, service = service(rightText, null))?.words != null)
        assertEquals(true, words(plain, service = service(null, rightText))?.timed)
        assertEquals(null, words(plain, service = service(otherText, otherText)))
    }

    @Test
    fun `synced lyrics stay when the texts agree, when nobody knows the artist or when it cannot be told`() {
        assertEquals("blind", shown(synced(rightText), Named(Lyrics.Simple(rightText), "Marin")).source)
        assertEquals("blind", shown(synced(otherText), Named(Lyrics.Simple(rightText), "exact")).source)
        assertEquals("blind", shown(synced(otherText), Named(Lyrics.Simple("La la la"), "Marin")).source)
        // The same Russian song in Latin letters is not another song.
        val latin = "My shli po ulitse i videli ogni bolshogo goroda\nNikto ne znal kuda vedyot doroga eta dlinnaya\nYa govoril tebe chto utro budet ochen kholodnym\nI veter pel nad kryshami pro leto i pro zimu"
        assertEquals("blind", shown(synced(russianText), Named(Lyrics.Simple(latin), "Marin")).source)
    }

    @Test
    fun `on a video, only lyrics with times are shown`() {
        val plain = FoundLyrics("s", listOf(Lyrics.Item("Paper boats", -1, -1)))
        val timed = FoundLyrics("s", listOf(Lyrics.Item("Paper boats", 1_000, 2_000)))
        assertTrue(timed.isReliable(video = true))
        assertFalse(plain.isReliable(video = true))
        assertTrue(plain.isReliable(video = false))
        // Times that run past the end are for another cut.
        assertFalse(FoundLyrics("s", listOf(Lyrics.Item("Paper boats", 90_000, 91_000))).checked(60_000).isReliable(video = true))
    }
}
