package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.clients.LyricsSearchClient
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.lyrics.LrcFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.math.abs

/** Synced lyrics of LRCLIB (https://lrclib.net), a free and open database that asks for no account. */
class LrcLibLyrics(private val http: OkHttpClient, private val server: HttpUrl = "https://lrclib.net/".toHttpUrl()) : LyricsSearchClient {
    @Serializable
    private data class Entry(
        val id: Long, val trackName: String? = null, val artistName: String? = null, val albumName: String? = null, val duration: Double? = null,
        val instrumental: Boolean = false, val plainLyrics: String? = null, val syncedLyrics: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    override suspend fun getSettingItems(): List<Setting> = emptyList()
    override fun setSettings(settings: Settings) = Unit // Nothing to set.

    override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> {
        val title = cleanTitle(track.title)
        val artist = track.artists.firstOrNull()?.name?.trim().orEmpty()
        if (title.isEmpty()) return emptyList<Lyrics>().toFeed()
        val seconds = track.duration?.let { it / 1000.0 }
        // The right version first: synced, then the closest in length.
        return search { addQueryParameter("track_name", title); if (artist.isNotEmpty()) addQueryParameter("artist_name", artist) }
            .sortedWith(compareBy({ it.syncedLyrics.isNullOrBlank() }, { e -> if (seconds == null || e.duration == null) 0.0 else abs(e.duration - seconds) }))
            .mapNotNull(::lyrics).toFeed()
    }

    override suspend fun searchLyrics(query: String): Feed<Lyrics> =
        if (query.isBlank()) emptyList<Lyrics>().toFeed() else search { addQueryParameter("q", query.trim()) }.mapNotNull(::lyrics).toFeed()

    override suspend fun loadLyrics(lyrics: Lyrics): Lyrics = lyrics // Already whole in the answers of a search.

    private suspend fun search(query: HttpUrl.Builder.() -> Unit): List<Entry> {
        val url = server.newBuilder().addPathSegments("api/search").apply(query).build()
        return runInterruptible(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).header("User-Agent", "EchoTube").build()).execute().use { answer ->
                if (!answer.isSuccessful) throw IOException("Server answered HTTP ${answer.code}")
                json.decodeFromString<List<Entry>>(answer.body.string())
            }
        }
    }

    private fun lyrics(entry: Entry): Lyrics? {
        val synced = entry.syncedLyrics?.takeIf { it.isNotBlank() }?.let(LrcFiles::parse)?.takeIf { it.isNotEmpty() }
        val text: Lyrics.Lyric = when {
            entry.instrumental -> return null
            synced != null -> Lyrics.Timed(synced)
            !entry.plainLyrics.isNullOrBlank() -> Lyrics.Simple(entry.plainLyrics)
            else -> return null
        }
        return Lyrics(entry.id.toString(), entry.trackName.orEmpty(), entry.artistName, text)
    }

    companion object {
        private val NOISE = Regex("""\s*[(\[][^)\]]*\b(official|video|audio|lyrics?|visuali[sz]er|clip|hd|4k|remaster(ed)?)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

        /** Without what titles of videos add: "(Official Video)", "[Lyrics]"… */
        internal fun cleanTitle(title: String): String = NOISE.replace(title, "").trim()
    }
}
