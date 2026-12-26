package dev.echodesktop.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.core.lyrics.voice.Phonemes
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

    @Test
    fun `a song is listened to once, and its text comes back whole`() {
        assumeTrue(VoiceListener(models).isAvailable, "ECHO_VOICE_MODELS not set")
        val audio = File(dir, "song.flac").apply { writeText("x") }
        var decoded = 0
        fun words() = HeardWords(File(dir, "kept"), VoiceListener(models)) { _, target, _ -> decoded++; tone(target, 13) }
        val first = assertNotNull(runBlocking { words().find(audio, lyrics, 13_000) })
        assertEquals(lyrics.lines.map { it.text }, first.words!!.map { line -> line.joinToString("") { it.text } })
        assertEquals(first, runBlocking { words().find(audio, lyrics, 13_000) })
        assertEquals(1, decoded)
        assertTrue(File(dir, "kept").list()!!.none { it.endsWith(".pcm") }, "the sound must not stay on the disk")
        // Another text, or another file under the same name, is another song.
        runBlocking { words().find(audio, lyrics.copy(lines = lyrics.lines.dropLast(1)), 13_000) }
        assertEquals(2, decoded)
    }

    @Test
    fun `the sounds cover the whole song`() {
        assumeTrue(VoiceListener(models).isAvailable, "ECHO_VOICE_MODELS not set")
        val raw = File(dir, "tone.pcm").also { tone(it, 30) }
        val heard = RawSoundFile(raw).use { VoiceListener(models).listen(it)!! }
        assertTrue(abs(heard.frames.size * heard.frameMs - 30_000) < 100)
        // Logarithms of shares: each row adds up to one.
        assertTrue(heard.frames.all { row -> row.size == Phonemes.CLASSES && abs(row.sumOf { kotlin.math.exp(it.toDouble()) } - 1) < 0.01 })
        assertNull(RawSoundFile(raw).use { VoiceListener(models).listen(it) { true } })
    }

    @Test
    fun `nothing is decoded without the models, without times, in energy saving or for a very long file`() = runBlocking {
        val audio = File(dir, "song.flac").apply { writeText("x") }
        val words = HeardWords(File(dir, "kept"), VoiceListener(File(dir, "none"))) { _, _, _ -> error("decoded") }
        assertNull(words.find(audio, lyrics, 200_000))
        assertNull(words.find(audio, lyrics, 200_000, onlyKept = true))
        assertNull(words.find(audio, lyrics, 3 * 3_600_000L))
        assertNull(words.find(audio, lyrics.copy(lines = lyrics.lines.map { it.copy(startTime = -1) }), 200_000))
    }
}
