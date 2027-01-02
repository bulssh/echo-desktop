package dev.echodesktop.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.core.lyrics.voice.Phonemes
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeardWordsTest {
    @TempDir
    lateinit var dir: File

    private val lyrics = FoundLyrics("test", listOf(Lyrics.Item("One small light", 1_000, 5_000), Lyrics.Item("", 5_000, 6_000), Lyrics.Item("over the sea", 6_000, 11_000)))

    /** The real models when the build has them (ECHO_VOICE_MODELS), as in the job that makes the installer. */
    private val models = File(System.getenv("ECHO_VOICE_MODELS") ?: "none")

    private fun tone(target: File, seconds: Int): Boolean {
        val out = ByteBuffer.allocate(seconds * VoiceListener.RATE * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(seconds * VoiceListener.RATE) { i ->
            val sample = (sin(2 * PI * 220 * i / VoiceListener.RATE) * 9_000).toInt().toShort()
            out.putShort(sample).putShort(sample)
        }
        target.writeBytes(out.array())
        return true
    }

    private fun HeardWords.last(song: HeardWords.Song, lyrics: FoundLyrics = this@HeardWordsTest.lyrics, durationMs: Long = 13_000, onlyKept: Boolean = false) =
        runBlocking { follow(song, lyrics, durationMs, onlyKept).toList().lastOrNull() }

    @Test
    fun `a song is listened to once, and its text comes back whole`() {
        assumeTrue(VoiceListener(models).isAvailable, "ECHO_VOICE_MODELS not set")
        val audio = File(dir, "song.flac").apply { writeText("x") }
        var decoded = 0
        fun words() = HeardWords(File(dir, "kept"), VoiceListener(models)) { _, target, _ -> decoded++; tone(target, 13) }
        val song = HeardWords.Song.of(audio)
        val first = assertNotNull(words().last(song))
        assertEquals(lyrics.lines.map { it.text }, first.words!!.map { line -> line.joinToString("") { it.text } })
        assertEquals(first, words().last(song))
        assertEquals(1, decoded)
        assertTrue(File(dir, "kept").list()!!.none { it.endsWith(".pcm") }, "the sound must not stay on the disk")
        // Another text, or another file under the same name, is another song.
        words().last(song, lyrics.copy(lines = lyrics.lines.dropLast(1)))
        assertEquals(2, decoded)
    }

    @Test
    fun `a text without times that the voice does not say is refused, once`() {
        assumeTrue(VoiceListener(models).isAvailable, "ECHO_VOICE_MODELS not set")
        var decoded = 0
        val words = HeardWords(File(dir, "kept"), VoiceListener(models)) { _, target, _ -> decoded++; tone(target, 30) }
        val plain = FoundLyrics("test", listOf("One small light", "over the sea", "nobody knows", "where it will be", "until the morning").map { Lyrics.Item(it, -1, -1) })
        val song = HeardWords.Song("online", "http://127.0.0.1/x", "song")
        repeat(2) { assertNull(words.last(song, plain, 30_000)) }
        assertEquals(1, decoded)
        assertTrue(words.isKept(song, plain))
    }

    @Test
    fun `a paused listening goes on from where it was`() {
        assumeTrue(VoiceListener(models).isAvailable, "ECHO_VOICE_MODELS not set")
        var asked = 0
        var decoded = 0
        val words = HeardWords(File(dir, "kept"), VoiceListener(models), { ++asked in 2..6 }) { _, target, _ -> decoded++; tone(target, 13) }
        val song = HeardWords.Song("paused", "x", "x")
        words.last(song)
        assertTrue(words.isKept(song, lyrics))
        assertTrue(asked > 6)
        assertEquals(1, decoded)
    }

    @Test
    fun `a song that cannot be read to its end is tried again`() {
        assumeTrue(VoiceListener(models).isAvailable, "ECHO_VOICE_MODELS not set")
        var decoded = 0
        val words = HeardWords(File(dir, "kept"), VoiceListener(models)) { _, target, _ -> decoded++; tone(target, 13); false }
        repeat(2) { words.last(HeardWords.Song("cut", "x", "song")) }
        assertEquals(2, decoded)
    }

    @Test
    fun `the sounds cover the whole song, also while it is still coming in`() {
        assumeTrue(VoiceListener(models).isAvailable, "ECHO_VOICE_MODELS not set")
        val whole = File(dir, "tone.pcm").also { tone(it, 30) }
        fun listen(sound: RawSoundFile) = sound.use { VoiceListener(models).listen(it).use { l -> generateSequence { l.next() }.toList() } }
        val frames = listen(RawSoundFile(whole)).flatten()
        assertTrue(abs(frames.size * VoiceListener.FRAME_MS - 30_000) < 100)
        // Logarithms of shares: each row adds up to one.
        assertTrue(frames.all { row -> row.size == Phonemes.CLASSES && abs(row.sumOf { kotlin.math.exp(it.toDouble()) } - 1) < 0.01 })
        val growing = File(dir, "growing.pcm")
        val writer = kotlin.concurrent.thread { whole.readBytes().asList().chunked(500_000).forEach { growing.appendBytes(it.toByteArray()); Thread.sleep(30) } }
        val parts = listen(RawSoundFile(growing) { !writer.isAlive })
        assertTrue(parts.size > 1)
        assertEquals(frames.size, parts.sumOf { it.size })
        assertTrue(parts.flatten().zip(frames).all { (a, b) -> a.contentEquals(b) })
        assertNull(RawSoundFile(whole).use { VoiceListener(models).listen(it).use { l -> l.next { true } } })
    }

    @Test
    fun `nothing is decoded without the models, in energy saving or for a very long file`() {
        val song = HeardWords.Song.of(File(dir, "song.flac").apply { writeText("x") })
        val words = HeardWords(File(dir, "kept"), VoiceListener(File(dir, "none"))) { _, _, _ -> error("decoded") }
        assertNull(words.last(song, durationMs = 200_000))
        assertNull(words.last(song, durationMs = 200_000, onlyKept = true))
        assertNull(words.last(song, durationMs = 3 * 3_600_000L))
        assertFalse(words.isKept(song, lyrics))
    }
}
