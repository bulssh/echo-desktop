package dev.echodesktop.app.voice

import android.os.Debug
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.echodesktop.app.platform.SongDecoder
import dev.echodesktop.app.platform.deviceAbis
import dev.echodesktop.app.platform.prepareListening
import dev.echodesktop.app.platform.voiceModels
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.playback.StreamCache
import dev.echodesktop.playback.StreamProxy
import dev.echodesktop.voice.HeardWords
import dev.echodesktop.voice.VoiceListener
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI
import kotlin.concurrent.thread

/** On an emulated phone only, with the songs made by tools/android-songs.sh: the decoders of Android are those of the system. */
class ListeningOnPhoneTest {
    private val test = InstrumentationRegistry.getInstrumentation()
    private val folder = File(test.targetContext.cacheDir, "listening-test").apply { mkdirs() }
    private val songs = test.context.assets.list("songs").orEmpty().sorted()

    private fun song(name: String) = File(folder, name).also { file -> test.context.assets.open("songs/$name").use { input -> file.outputStream().use(input::copyTo) } }
    private fun say(text: String) { Log.i(TAG, text) }

    @Test fun everyFormatKeepsItsLength() {
        assumeTrue(songs.isNotEmpty())
        val wrong = songs.filter { name ->
            val file = song(name)
            val seconds = listOf(file.path, null).map { path -> if (path != null) seconds(path) else followed(file) { seconds(it) } }
            say("$name: decoded $seconds s")
            file.delete()
            seconds.any { it !in SECONDS - 1..SECONDS + 1 }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun aSongIsListenedToUpToItsEnd() {
        assumeTrue(songs.isNotEmpty())
        val parts = ListeningParts(voiceModels(), deviceAbis().orEmpty())
        if (!parts.isComplete) parts.fetch(OkHttpClient(), stopped = { false }) {}
        val lines = List(LINES) { Lyrics.Item("we sing another little line of this song", it * 5_000L, it * 5_000L + 4_000) }
        for (name in listOf("flac16-44.flac", "mp3-320.mp3")) {
            val file = song(name)
            val before = memory()
            var most = before
            var over = false
            val watch = thread { while (!over) { memory().let { if (it[0] > most[0]) most = it }; Thread.sleep(500) } }
            val start = System.nanoTime()
            val kept = File(folder, "kept").apply { deleteRecursively() }
            val words = HeardWords(kept, VoiceListener(voiceModels(), littleMemory = true, prepare = ::prepareListening), decode = SongDecoder::decode)
            followed(file) { address -> runBlocking { words.follow(HeardWords.Song(name, address, name), FoundLyrics("test", lines), SECONDS * 1_000L).toList() } }
            say("$name: listened to in ${(System.nanoTime() - start) / 1_000_000} ms, MB in all, Java, native: before $before, at most $most, after ${memory()}")
            over = true; watch.join(); file.delete()
            assertTrue("$name was not heard to its end", kept.listFiles().orEmpty().any { it.name.length == 64 })
        }
    }

    private fun memory(): List<Int> = Debug.MemoryInfo().also(Debug::getMemoryInfo).let { m -> listOf(m.totalPss, m.getMemoryStat("summary.java-heap").toInt(), m.getMemoryStat("summary.native-heap").toInt()).map { it / 1024 } }

    private fun seconds(source: String): Long {
        val raw = File(folder, "sound.pcm")
        val start = System.nanoTime()
        val done = SongDecoder.decode(source, raw) { System.nanoTime() - start > 180_000_000_000 || raw.length() > SECONDS * 4L * 44_100 * 6 }
        return (raw.length() / 4 / 44_100).also { say("whole $done, ${raw.length()} bytes"); raw.delete() }
    }

    /** As when the player keeps the song while it is listened to. */
    private fun <T> followed(file: File, use: (String) -> T): T {
        val kept = File(folder, "streams").apply { deleteRecursively() }
        return StreamProxy(cache = StreamCache(kept) { 1L shl 30 }).use { proxy ->
            val played = proxy.register(Streamable.InputProvider { position, _ -> file.inputStream().also { it.skip(position) } to file.length() - position }, "song")
            val player = thread { URI(played).toURL().openStream().use { input -> val part = ByteArray(1 shl 16); while (input.read(part) >= 0) Thread.sleep(2) } }
            try { use(proxy.follow(played)!!) } finally { player.join() }
        }
    }

    private companion object {
        const val TAG = "EchoListeningTest"
        const val SECONDS = 240L
        const val LINES = 45
    }
}
