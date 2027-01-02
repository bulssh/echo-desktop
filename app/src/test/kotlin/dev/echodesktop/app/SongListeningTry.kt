package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.core.lyrics.voice.Phonemes
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.loader.ExtensionFolders
import dev.echodesktop.extensions.loader.ExtensionInstantiator
import dev.echodesktop.playback.mpv.SoundDecoder
import dev.echodesktop.voice.HeardWords
import dev.echodesktop.voice.VoiceListener
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** By hand only (TRY_… variables): lyrics of an extension placed on a song that the player kept. Prints counts and times, never the text. */
class SongListeningTry {
    @TempDir lateinit var dir: File

    @Test fun run() {
        val env = System.getenv()
        assumeTrue(env["TRY_EAPK"] != null)
        env["TRY_ONNX"]?.let { System.setProperty("jna.library.path", it); System.setProperty("onnxruntime.native.path", it) }
        val eapk = EapkFile.open(File(env.getValue("TRY_EAPK")))
        val (client, _) = ExtensionInstantiator(File(dir, "code")).instantiate(eapk, ExtensionFolders(File(dir, "f"), File(dir, "c"), File(dir, "e")))
        client.setSettings(dev.echodesktop.core.settings.KeyValueStore(File(dir, "s.json")))
        val title = env.getValue("TRY_TITLE"); val artist = env.getValue("TRY_ARTIST")
        val lyrics = runBlocking {
            client.onInitialize()
            val c = client as LyricsClient
            val feed = c.searchTrackLyrics("deezer", Track("1", title, artists = listOf(Artist("1", artist))))
            val found = feed.getPagedData(feed.tabs.firstOrNull()).pagedData.loadPage(null).data
            println("TRY results ${found.size}")
            c.loadLyrics(found.first())
        }
        val lines = when (val l = lyrics.lyrics) {
            is Lyrics.Simple -> l.text.lines().filter { it.isNotBlank() }.map { Lyrics.Item(it, -1, -1) }
            is Lyrics.Timed -> l.list
            else -> error("kind ${l?.javaClass}")
        }
        println("TRY lines ${lines.size}, language ${Phonemes.language(lines.map { it.text })}, per line ${lines.groupingBy { Phonemes.languageOf(it.text, Phonemes.language(lines.map { l -> l.text })!!) }.eachCount()}")
        val audio = File(dir, "song.bin")
        audio.outputStream().use { out -> File(env.getValue("TRY_PIECES")).listFiles()!!.filter { it.name.toIntOrNull() != null }.sortedBy { it.name.toInt() }.forEach { p -> p.inputStream().use { it.copyTo(out) } } }
        val pcm = File(dir, "length.pcm")
        check(SoundDecoder.decode(audio, pcm)) { "not decoded" }
        val ms = pcm.length() / 4 * 1000 / 44_100
        pcm.delete()
        println("TRY length $ms ms")
        val listener = VoiceListener(File(env.getValue("TRY_MODELS")))
        check(listener.isAvailable)
        val start = System.nanoTime()
        val all = runBlocking { HeardWords(File(dir, "kept"), listener) { s, t, stop -> SoundDecoder.decode(s, t, stop) }.follow(HeardWords.Song.of(audio), FoundLyrics("x", lines), ms).toList() }
        val last = all.lastOrNull()
        println("TRY heard in ${(System.nanoTime() - start) / 1_000_000} ms, ${all.size} answers, lines with words ${last?.words?.count { it.isNotEmpty() }} of ${lines.size}")
        println("TRY starts " + last?.lines?.map { it.startTime / 100 / 10.0 })
    }
}
