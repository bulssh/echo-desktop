package dev.echodesktop.extensions

import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.loader.ExtensionFolders
import dev.echodesktop.extensions.loader.ExtensionInstantiator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Report only: which public lyrics sources give the times of the words, on a few well-known songs.
 * No text is printed. Runs with the files of [RealExtensionsCompatTest].
 */
class RealExtensionsLyricsTest {
    @TempDir
    lateinit var dir: File

    private val songs = listOf(
        track("Blinding Lights", "The Weeknd", 200), track("Bohemian Rhapsody", "Queen", 354), track("bad guy", "Billie Eilish", 194),
        track("Alors on danse", "Stromae", 206), track("Formidable", "Stromae", 214), track("La Vie en rose", "Édith Piaf", 187),
        track("DESPECHÁ", "ROSALÍA", 157), track("アイドル", "YOASOBI", 213), track("Get Lucky", "Daft Punk", 369), track("Jolene", "Dolly Parton", 161),
    )

    private fun track(title: String, artist: String, seconds: Long) = Track(title, title, artists = listOf(Artist(artist, artist)), duration = seconds * 1000)

    @Test
    fun `sources of word times`() {
        val folder = System.getenv("ECHO_REAL_EXTENSIONS_DIR")?.let(::File)
        assumeTrue(folder != null && folder.isDirectory, "ECHO_REAL_EXTENSIONS_DIR not set")
        for (file in folder!!.listFiles { f -> f.extension == "eapk" }.orEmpty().sorted()) {
            val eapk = runCatching { EapkFile.open(file) }.getOrNull() ?: continue
            if (eapk.manifest.type == ExtensionType.LYRICS) runCatching { extension(eapk) }.onFailure { println("WORDS ${eapk.manifest.id}: $it") }
        }
        http("lrclib", "https://lrclib.net/api/get", "track_name", "artist_name") { Regex("\"hasWordSync\":\\s*(true|false)").find(it)?.value ?: "no field" }
        http("unison", "https://unison.betterlyrics.org/lyrics", "song", "artist") { Regex("\"syncType\":\\s*\"\\w+\"").find(it)?.value ?: "no field" }
    }

    private fun extension(eapk: EapkFile) {
        val id = eapk.manifest.id
        val folders = ExtensionFolders(File(dir, "$id/files"), File(dir, "$id/cache"), File(dir, "$id/ext"))
        val (client, loader) = ExtensionInstantiator(File(dir, "code-$id")).instantiate(eapk, folders)
        loader.use {
            val lyrics = client as? LyricsClient ?: return
            client.setSettings(KeyValueStore(File(dir, "$id.json")))
            runBlocking {
                withTimeout(30_000) { client.onInitialize() }
                println("WORDS $id settings: " + withTimeout(30_000) { client.getSettingItems() }.joinToString { it.title })
                for (song in songs) println("WORDS $id ${song.title}: " + runCatching { withTimeout(20_000) { kind(lyrics, song) } }.getOrElse { it.toString().take(120) })
            }
        }
    }

    private suspend fun kind(client: LyricsClient, song: Track): String {
        val first = client.searchTrackLyrics("test", song).pagedDataOfFirst().loadPage(null).data.firstOrNull() ?: return "nothing"
        val found = if (first.lyrics == null) client.loadLyrics(first) else first
        return when (val text = found.lyrics) {
            null -> "no text"
            is Lyrics.Simple -> "plain"
            is Lyrics.Timed -> "lines (${text.list.size})"
            is Lyrics.WordByWord -> "words (${text.list.size} lines, ${text.list.sumOf { it.size }} words, spaces kept: ${text.list.flatten().any { it.text.endsWith(" ") }})"
        }
    }

    private fun http(name: String, address: String, title: String, artist: String, read: (String) -> String) {
        val http = OkHttpClient()
        for (song in songs) {
            val url = address.toHttpUrl().newBuilder().addQueryParameter(title, song.title).addQueryParameter(artist, song.artists.first().name)
                .addQueryParameter("duration", "${song.duration!! / 1000}").build()
            val result = runCatching {
                http.newCall(Request.Builder().url(url).header("User-Agent", "EchoDesktop/0.5").build()).execute().use { r ->
                    val body = r.body.string()
                    "${r.code} ${read(body)}" + if (song == songs.first()) " fields: " + Regex("\"(\\w+)\":").findAll(body.take(3_000)).map { it.groupValues[1] }.distinct().joinToString() else ""
                }
            }
            println("WORDS $name ${song.title}: ${result.getOrElse { it.toString().take(120) }}")
        }
    }
}
