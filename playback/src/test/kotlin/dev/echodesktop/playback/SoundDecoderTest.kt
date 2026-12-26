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

    @Test
    fun `decodes a stream while it is still being downloaded for the player`() {
        val song = Wav.sine(File(dir, "song.wav"), seconds = 40).readBytes()
        val cache = StreamCache(File(dir, "streams")) { 100_000_000L }
        val entry = cache.entry("a")
        val info = StreamCache.Info(song.size.toLong(), "audio/wav")
        val pieces = song.toList().chunked(StreamCache.PIECE.toInt()).map { it.toByteArray() }
        assertTrue(pieces.size > 2)
        StreamProxy(cache = cache).use { proxy ->
            val url = proxy.follow(proxy.register(dev.brahmkshatriya.echo.common.models.NetworkRequest("http://127.0.0.1:1/never-asked"), "a"))!!
            val target = File(dir, "stream.pcm")
            val done = java.util.concurrent.CompletableFuture.supplyAsync { SoundDecoder.decode(url, target) }
            entry.write(0, pieces[0], info)
            val limit = System.nanoTime() + 10_000_000_000
            while (target.length() < 100_000 && System.nanoTime() < limit) Thread.sleep(50)
            assertTrue(target.length() >= 100_000 && !done.isDone, "the beginning is there before the end: ${target.length()}")
            pieces.drop(1).forEachIndexed { i, piece -> entry.write(i + 1L, piece, info) }
            assertTrue(done.get(20, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(abs(target.length() - 40 * 44_100 * 4L) < 44_100 / 10 * 4, "${target.length()} bytes")
        }
    }
}
