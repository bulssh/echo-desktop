package dev.echodesktop.extensions

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.lyrics.BetterLyricsWords
import dev.echodesktop.core.lyrics.LrclibWords
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Report only: which of some well-known songs the lyrics databases time word by word, and what it costs. No text is
 * printed. Runs in the CI job that has an open network, with [RealExtensionsCompatTest].
 */
class RealWordTimesTest {
    private val songs = mapOf(
        "French, old" to listOf(
            "La Vie en rose" to "Édith Piaf", "La Bohème" to "Charles Aznavour", "Ne me quitte pas" to "Jacques Brel", "Les Champs-Élysées" to "Joe Dassin",
            "Que je t'aime" to "Johnny Hallyday", "Il est cinq heures, Paris s'éveille" to "Jacques Dutronc", "Voyage, voyage" to "Desireless", "Je te promets" to "Johnny Hallyday",
            "L'Aigle noir" to "Barbara", "Et si tu n'existais pas" to "Joe Dassin", "La Javanaise" to "Serge Gainsbourg", "Mistral gagnant" to "Renaud", "Foule sentimentale" to "Alain Souchon",
        ),
        "French, recent" to listOf(
            "Alors on danse" to "Stromae", "Formidable" to "Stromae", "Je veux" to "Zaz", "Dernière danse" to "Indila", "Balance ton quoi" to "Angèle",
            "Djadja" to "Aya Nakamura", "Basique" to "Orelsan", "Avenir" to "Louane",
            "Papaoutai" to "Stromae", "Sur ma route" to "Black M", "Bruxelles je t'aime" to "Angèle", "Andalouse" to "Kendji Girac", "Ramenez la coupe à la maison" to "Vegedream",
        ),
        "English" to listOf(
            "Blinding Lights" to "The Weeknd", "Bohemian Rhapsody" to "Queen", "bad guy" to "Billie Eilish", "Get Lucky" to "Daft Punk", "Jolene" to "Dolly Parton",
            "Wonderwall" to "Oasis", "Lose Yourself" to "Eminem", "Dreams" to "Fleetwood Mac",
        ),
        "Others" to listOf(
            "DESPECHÁ" to "ROSALÍA", "Despacito" to "Luis Fonsi", "アイドル" to "YOASOBI", "99 Luftballons" to "Nena", "Volare" to "Domenico Modugno", "La camisa negra" to "Juanes", "Lemon" to "米津玄師", "Dragostea Din Tei" to "O-Zone",
        ),
    )

    @Test
    fun `sources of word times`() {
        assumeTrue(System.getenv("ECHO_REAL_EXTENSIONS_DIR") != null, "ECHO_REAL_EXTENSIONS_DIR not set")
        val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()
        val codes = mutableListOf<Int>()
        var bytes = 0
        val get: suspend (String) -> String? = { url ->
            Thread.sleep(PAUSE_MS) // The databases are free: stay well under what they allow.
            http.newCall(Request.Builder().url(url).header("User-Agent", "EchoDesktop/test").build()).execute().use { r ->
                codes += r.code
                if (r.isSuccessful) r.body.string().also { bytes += it.length } else null
            }
        }
        val services = listOf(LrclibWords(get), BetterLyricsWords(get))
        for ((kind, list) in songs) {
            val had = IntArray(services.size)
            var exact = 0
            var any = 0
            for ((title, artist) in list) {
                val known = runCatching { runBlocking { catalogue(title, artist, get) } }.getOrNull()
                val seconds = known?.first
                val song = Track(title, title, artists = listOf(Artist(artist, artist)), duration = seconds?.let { it * 1000 }, album = known?.second?.let { Album(it, it) })
                val report = services.mapIndexed { i, service ->
                    codes.clear(); bytes = 0
                    val found = runCatching { runBlocking { service.find(song, song.duration) } }
                    val words = found.getOrNull()?.words
                    if (words != null) { had[i]++; if (i == 0 && codes.size == 1) exact++ }
                    words to "${service.name} $codes ${bytes / 1024} KB: " + (found.exceptionOrNull()?.toString()?.take(100) ?: words?.let { "${it.size} lines, ${it.sumOf { line -> line.size }} words" } ?: "nothing")
                }
                if (report.any { it.first != null }) any++
                println("WORDS $title, $seconds s | " + report.joinToString(" | ") { it.second } + " | " + unison(song, get) + " | " + kugou(song, get))
            }
            println("WORDS TOTAL $kind, ${list.size} songs: LRCLIB $exact with the first entry, ${had[0]} with the others; Better Lyrics ${had[1]}; together $any")
        }
    }

    /** Length and album of the song in the public catalogue of Deezer. */
    private suspend fun catalogue(title: String, artist: String, get: suspend (String) -> String?): Pair<Long, String>? =
        listOf("artist:\"$artist\" track:\"$title\"", "$artist $title").firstNotNullOfOrNull { question ->
            val answer = get("https://api.deezer.com/search?limit=1&q=" + encoded(question)) ?: return@firstNotNullOfOrNull null
            val first = Json.parseToJsonElement(answer).jsonObject["data"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@firstNotNullOfOrNull null
            first.getValue("duration").jsonPrimitive.long to first.getValue("album").jsonObject.getValue("title").jsonPrimitive.content
        }

    /** Not used by the application: what the KuGou part of Better Lyrics answers. */
    private fun kugou(song: Track, get: suspend (String) -> String?): String = runCatching {
        val page = runBlocking { get("https://api.betterlyrics.org/kugou/getLyrics?s=${encoded(song.title)}&a=${encoded(song.artists.first().name)}&d=${(song.duration ?: 0) / 1000}") } ?: return "KuGou: nothing"
        val fields = Json.parseToJsonElement(page).jsonObject
        val text = (fields["lyrics"] as? JsonPrimitive)?.content.orEmpty()
        "KuGou: ${fields.keys}, words ${Regex("""<\d+,\d+""").containsMatchIn(text)}"
    }.getOrElse { "KuGou: ${it.toString().take(80)}" }

    /** Not used by the application: what the Unison database would add. */
    private fun unison(song: Track, get: suspend (String) -> String?): String = runCatching {
        val seconds = song.duration?.let { "&duration=${it / 1000}" }.orEmpty()
        val page = runBlocking { get("https://unison.betterlyrics.org/lyrics?song=${encoded(song.title)}&artist=${encoded(song.artists.first().name)}$seconds") } ?: return "Unison: nothing"
        val data = Json.parseToJsonElement(page).jsonObject["data"]?.jsonObject ?: return "Unison: no data"
        "Unison: " + listOf("format", "syncType").joinToString { (data[it] as? JsonPrimitive)?.content.orEmpty() }
    }.getOrElse { "Unison: ${it.toString().take(80)}" }

    private fun encoded(text: String) = URLEncoder.encode(text, Charsets.UTF_8)

    private companion object { const val PAUSE_MS = 700L }
}
