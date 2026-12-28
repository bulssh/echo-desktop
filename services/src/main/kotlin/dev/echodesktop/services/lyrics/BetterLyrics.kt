package dev.echodesktop.services.lyrics

import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.lyrics.BetterLyricsWords
import dev.echodesktop.services.USER_AGENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Lyrics timed word by word, from Better Lyrics (https://betterlyrics.org). Songs already known there are
 * answered without a key; the others are refused, which is an empty answer here.
 */
class BetterLyrics(private val http: OkHttpClient, server: String = "https://api.betterlyrics.org") : LyricsClient {
    private val service = BetterLyricsWords(server, ::page)

    override suspend fun getSettingItems(): List<Setting> = emptyList()
    override fun setSettings(settings: Settings) = Unit // Nothing to set.

    override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> {
        val found = service.any(track, track.duration) ?: return emptyList<Lyrics>().toFeed()
        val text = found.words?.let(Lyrics::WordByWord) ?: Lyrics.Timed(found.lines)
        // The service does not say whose song it is: naming the artist here would pass the question for an answer.
        return listOf(Lyrics(track.id, track.title, metadata.name, text)).toFeed()
    }

    override suspend fun loadLyrics(lyrics: Lyrics): Lyrics = lyrics // Already whole in the answer of a search.

    private suspend fun page(url: String): String? = runInterruptible(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { if (it.isSuccessful) it.body.string() else null }
    }

    companion object {
        val metadata = lyricsMetadata(
            BetterLyrics::class.java, "better_lyrics", "Better Lyrics", "Lyrics timed word by word, from betterlyrics.org", "https://betterlyrics.org",
        )
    }
}
