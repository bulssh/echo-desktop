package dev.echodesktop.services.lyrics

import dev.brahmkshatriya.echo.common.clients.LyricsSearchClient
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.SettingSwitch
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.services.fetch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/** Lyrics of Genius (https://genius.com), without times: its public search, then the page of the song. */
class GeniusLyrics(
    private val http: OkHttpClient,
    /** Translates a text of the interface. */
    private val tr: (String) -> String = { it },
    private val server: HttpUrl = "https://genius.com/".toHttpUrl(),
) : LyricsSearchClient {
    @Serializable
    private data class Song(val title: String = "", @SerialName("artist_names") val artists: String = "", val path: String = "", val instrumental: Boolean = false)

    @Serializable
    private data class Hit(val type: String = "", val result: Song = Song())

    @Serializable
    private data class Section(val hits: List<Hit> = emptyList())

    @Serializable
    private data class Sections(val sections: List<Section> = emptyList())

    @Serializable
    private data class Answer(val response: Sections = Sections())

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private var settings: Settings? = null

    override fun setSettings(settings: Settings) {
        this.settings = settings
    }

    override suspend fun getSettingItems(): List<Setting> = listOf(
        SettingSwitch(tr("Hide the names of the sections"), KEY_CLEAN, tr("Without [Verse], [Chorus]… between the lines"), false),
    )

    override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> {
        val title = SongTitle.clean(track.title)
        val artist = track.artists.firstOrNull()?.name?.trim().orEmpty()
        return search("$title $artist".trim()).ifEmpty { if (artist.isEmpty()) emptyList() else search(title) }.toFeed()
    }

    override suspend fun searchLyrics(query: String): Feed<Lyrics> = search(query.trim()).toFeed()

    private suspend fun search(query: String): List<Lyrics> {
        if (query.isEmpty()) return emptyList()
        val url = server.newBuilder().addPathSegments("api/search/song").addQueryParameter("q", query.take(MAX_QUERY)).build()
        val answer = http.fetch(url)?.let { json.decodeFromString<Answer>(it) } ?: return emptyList()
        return answer.response.sections.flatMap { it.hits }.map { it.result }
            .filter { !it.instrumental && PATH.matches(it.path) }.distinctBy { it.path }
            .map { Lyrics(it.path, it.title, it.artists) }
    }

    override suspend fun loadLyrics(lyrics: Lyrics): Lyrics {
        // The id names a page of the site, and nothing else.
        val url = lyrics.id.takeIf(PATH::matches)?.let(server::resolve) ?: return lyrics
        val text = http.fetch(url)?.let { text(it, withoutSections = settings?.getBoolean(KEY_CLEAN) ?: false) }
        return if (text.isNullOrBlank()) lyrics else lyrics.copy(lyrics = Lyrics.Simple(text))
    }

    companion object {
        private const val KEY_CLEAN = "clean_headers"
        private const val MAX_QUERY = 200
        private val PATH = Regex("/[A-Za-z0-9%._~-]+-lyrics")
        private val SECTION = Regex("""^\[[^]]*]$""")
        private val BLANKS = Regex("\n{3,}")

        val metadata = lyricsMetadata(GeniusLyrics::class.java, "genius_lyrics", "Genius", "Lyrics of genius.com, without times", "https://genius.com")

        /** The words of the song in the [page] that shows them. */
        internal fun text(page: String, withoutSections: Boolean): String = buildString {
            for (part in Jsoup.parse(page).select("[data-lyrics-container=true]")) {
                // The number of contributors and the title, which the site leaves out of a copy as well.
                part.select("[data-exclude-from-selection=true]").remove()
                write(part)
                append('\n')
            }
        }.lines().map { it.trim() }.filterNot { withoutSections && SECTION.matches(it) }.joinToString("\n").replace(BLANKS, "\n\n").trim()

        private fun StringBuilder.write(element: Element) {
            for (node in element.childNodes()) {
                if (node is TextNode) append(node.text()) else if (node is Element) { if (node.normalName() == "br") append('\n') else write(node) }
            }
        }
    }
}
