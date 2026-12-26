package dev.echodesktop.playback

import dev.echodesktop.playback.mpv.MpvEngine
import dev.echodesktop.playback.mpv.SoundDecoder
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.abs
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SoundDecoderTest {
    @TempDir
    lateinit var dir: File

    @BeforeEach
    fun libmpv() = assumeTrue(runCatching { MpvEngine(audioOutput = "null").close() }.isSuccess, "libmpv not available")

    @Test
    fun `decodes a whole file to two channels, faster than it plays`() {
        val target = File(dir, "Été.pcm")
        val start = System.nanoTime()
        assertTrue(SoundDecoder.decode(Wav.sine(File(dir, "Été.wav"), seconds = 20), target))
        assertTrue(System.nanoTime() - start < 10_000_000_000)
        val bytes = target.readBytes()
        assertTrue(abs(bytes.size - 20 * 44_100 * 4) < 44_100 / 10 * 4, "${bytes.size} bytes")
        // The same sound on the left and on the right.
        assertTrue((0 until bytes.size step 4_000).all { bytes[it] == bytes[it + 2] && bytes[it + 1] == bytes[it + 3] })
        assertTrue(bytes.any { it.toInt() != 0 })
    }

    @Test
    fun `gives up on a broken file, and when asked to stop`() {
        val broken = File(dir, "broken.mp3").apply { writeText("not a sound") }
        assertFalse(SoundDecoder.decode(broken, File(dir, "a.pcm")))
        assertFalse(SoundDecoder.decode(Wav.sine(File(dir, "tone.wav"), seconds = 1), File(dir, "b.pcm")) { true })
    }
}
