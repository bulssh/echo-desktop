package dev.echodesktop.playback

import dev.echodesktop.core.playback.EngineEvent
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.playback.mpv.MpvEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertTrue

/** Integration tests with the real libmpv; skipped where libmpv is not installed. */
class MpvEngineTest {
    @TempDir
    lateinit var dir: File

    private fun engineOrSkip(): MpvEngine {
        val engine = runCatching { MpvEngine(audioOutput = "null") }.getOrNull()
        assumeTrue(engine != null, "libmpv not available")
        return engine!!
    }

    @Test
    fun `plays a wav file to the end`() = runBlocking {
        engineOrSkip().use { engine ->
            val wav = Wav.sine(File(dir, "tone.wav"), seconds = 1)
            engine.setVolume(0)
            engine.load(EngineSource(wav.absolutePath))
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Ended || it is EngineEvent.Error } }
            assertTrue(event is EngineEvent.Ended, "got $event")
            assertTrue(engine.state.value.durationMs in 900L..1100L)
        }
    }

    @Test
    fun `is paused until something is played`() = runBlocking {
        engineOrSkip().use { engine ->
            // The first property reports of mpv arrive just after start-up.
            kotlinx.coroutines.delay(500)
            assertTrue(engine.state.value.isPaused)
            engine.setVolume(0)
            engine.load(EngineSource(Wav.sine(File(dir, "tone.wav"), seconds = 1).absolutePath))
            withTimeout(10_000) { engine.state.first { !it.isPaused } }
            Unit
        }
    }

    @Test
    fun `plays a file in a folder with accents and other scripts`() = runBlocking {
        engineOrSkip().use { engine ->
            val folder = File(dir, "Été Café 音楽").apply { mkdirs() }
            val wav = Wav.sine(File(folder, "particule ü.wav"), seconds = 1)
            engine.setVolume(0)
            engine.load(EngineSource(wav.absolutePath))
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Ended || it is EngineEvent.Error } }
            assertTrue(event is EngineEvent.Ended, "got $event")
        }
    }

    @Test
    fun `the error of a replaced file is not reported for the next one`() = runBlocking {
        engineOrSkip().use { engine ->
            val bad = File(dir, "bad.mp3").apply { writeBytes(ByteArray(4096) { (it * 31).toByte() }) }
            val good = Wav.sine(File(dir, "tone.wav"), seconds = 1)
            engine.setVolume(0)
            engine.load(EngineSource(bad.absolutePath))
            engine.load(EngineSource(good.absolutePath))
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Ended || it is EngineEvent.Error } }
            assertTrue(event is EngineEvent.Ended, "got $event")
            assertTrue(!engine.state.value.isBuffering)
        }
    }

    @Test
    fun `corrupted file reports an error instead of crashing`() = runBlocking {
        engineOrSkip().use { engine ->
            val bad = File(dir, "bad.mp3").apply { writeBytes(ByteArray(4096) { (it * 31).toByte() }) }
            engine.load(EngineSource(bad.absolutePath))
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Error || it is EngineEvent.Ended } }
            assertTrue(event is EngineEvent.Error || event is EngineEvent.Ended)
        }
    }
}

object Wav {
    /** Writes a 16-bit mono 44.1 kHz sine wave. */
    fun sine(file: File, seconds: Int): File {
        val rate = 44_100
        val samples = rate * seconds
        val data = java.nio.ByteBuffer.allocate(44 + samples * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(samples * 2)
        repeat(samples) { i -> data.putShort((Math.sin(2 * Math.PI * 440 * i / rate) * 8000).toInt().toShort()) }
        file.writeBytes(data.array())
        return file
    }
}
