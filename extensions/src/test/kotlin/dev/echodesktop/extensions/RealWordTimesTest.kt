package dev.echodesktop.extensions

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.lyrics.BetterLyricsWords
import dev.echodesktop.core.lyrics.LrclibWords
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Report only: which of a few well-known songs the lyrics databases time word by word. No text is
 * printed. Runs in the CI job that has an open network, with [RealExtensionsCompatTest].
 */
class RealWordTimesTest {
    private val songs = listOf(
        track("Blinding Lights", "The Weeknd", 200), track("Bohemian Rhapsody", "Queen", 354), track("bad guy", "Billie Eilish", 194),
        track("Alors on danse", "Stromae", 206), track("Formidable", "Stromae", 214), track("La Vie en rose", "Édith Piaf", 187),
        track("DESPECHÁ", "ROSALÍA", 157), track("アイドル", "YOASOBI", 213), track("Get Lucky", "Daft Punk", 369), track("Jolene", "Dolly Parton", 161),
    )

    private fun track(title: String, artist: String, seconds: Long) = Track(title, title, artists = listOf(Artist(artist, artist)), duration = seconds * 1000)

    @Test
    fun `sources of word times`() {
        assumeTrue(System.getenv("ECHO_REAL_EXTENSIONS_DIR") != null, "ECHO_REAL_EXTENSIONS_DIR not set")
        val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()
        val codes = mutableListOf<Int>()
        val get: suspend (String) -> String? = { url ->
            http.newCall(Request.Builder().url(url).header("User-Agent", "EchoDesktop/test").build()).execute().use { r ->
                codes += r.code
                if (r.isSuccessful) r.body.string() else null
            }
        }
        for (service in listOf(BetterLyricsWords(get = get), LrclibWords(get))) for (song in songs) {
            codes.clear()
            val found = runCatching { runBlocking { service.find(song, song.duration) } }
            val words = found.getOrNull()?.words
            println("WORDS ${service.name}, ${song.title}: $codes " + when {
                found.isFailure -> found.exceptionOrNull().toString().take(150)
                words == null -> "nothing"
                else -> "${words.size} lines, ${words.sumOf { it.size }} words, first at ${words.first().first().startTime} ms"
            })
        }
    }
}
