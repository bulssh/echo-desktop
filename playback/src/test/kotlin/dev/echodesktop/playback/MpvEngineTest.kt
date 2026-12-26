package dev.echodesktop.playback

import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.EngineEvent
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.playback.mpv.MpvEngine
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Integration tests with the real libmpv; skipped where libmpv is not installed. */
class MpvEngineTest {
    @TempDir
    lateinit var dir: File

    private fun engineOrSkip(releaseDelayMs: Long = 2_000): MpvEngine {
        val engine = runCatching { MpvEngine(audioOutput = "null", releaseDelayMs = releaseDelayMs) }.getOrNull()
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
    fun `the limiter follows the volume set before playback and across files`() = runBlocking {
        engineOrSkip().use { engine ->
            val wav = Wav.sine(File(dir, "tone.wav"), seconds = 2).absolutePath
            // Effects first, at the default volume 100, then the user's volume with nothing loaded.
            engine.setEffects(AudioEffects(bassBoostDb = 15))
            engine.setVolume(20)
            val idle = engine.properties()["af"].orEmpty()
            assertTrue("level_in=0.015625" in idle && "level_out=64.000000" in idle, idle)
            engine.load(EngineSource(wav))
            withTimeout(10_000) { engine.state.first { it.positionMs > 200 } }
            // Changed live during playback, then written for the next file.
            engine.setVolume(50)
            engine.load(EngineSource(wav))
            val next = engine.properties()["af"].orEmpty()
            assertTrue("level_in=0.125000" in next && "level_out=8.000000" in next, next)
            withTimeout(10_000) { engine.state.first { it.positionMs > 200 } }
            // A seek rebuilds the filters too: the option must hold the new levels first.
            engine.setVolume(100)
            engine.seekTo(100)
            val seek = engine.properties()["af"].orEmpty()
            assertTrue("level_out=1.000000" in seek, seek)
        }
    }

    @Test
    fun `the adaptive bass plays through pause, seek and the next track`() = runBlocking {
        engineOrSkip(releaseDelayMs = 200).use { engine ->
            val bass = Wav.sine(File(dir, "bass.wav"), seconds = 4, hz = 60.0, amplitude = 20_000).absolutePath
            engine.setVolume(20)
            engine.setEffects(AudioEffects(bassBoostDb = 15, adaptiveBass = true, visualizer = true))
            assertTrue("acrossover" in engine.properties()["af"].orEmpty(), engine.properties()["af"])
            suspend fun sounds() = withTimeout(5_000) { while ((engine.level() ?: 0f) <= 0f) delay(20) }
            engine.load(EngineSource(bass))
            withTimeout(10_000) { engine.state.first { it.positionMs > 300 } }
            sounds()
            // Paused past the output release, then played: the output is switched and the filters rebuilt.
            engine.pause()
            delay(600)
            engine.play()
            withTimeout(5_000) { engine.state.first { !it.isPaused && it.positionMs > 600 } }
            sounds()
            engine.seekTo(2_000)
            withTimeout(5_000) { engine.state.first { it.positionMs > 2_100 } }
            sounds()
            engine.load(EngineSource(bass))
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Ended || it is EngineEvent.Error } }
            assertTrue(event is EngineEvent.Ended, "got $event")
        }
    }

    @Test
    fun `slowed playback with the pitch kept follows the song`() = runBlocking {
        engineOrSkip(releaseDelayMs = 200).use { engine ->
            val tone = Wav.sine(File(dir, "tone.wav"), seconds = 4).absolutePath
            suspend fun sounds() = withTimeout(5_000) { while ((engine.level() ?: 0f) <= 0f) delay(20) }
            suspend fun reach(ms: Long) = withTimeout(10_000) { engine.state.first { it.positionMs > ms } }
            engine.setVolume(20)
            val slow = AudioEffects(speed = 0.5, bassBoostDb = 10, visualizer = true)
            engine.setEffects(slow)
            val chain = engine.properties()["af"].orEmpty()
            assertTrue("rubberband" in chain && "bass=" in chain, chain)
            engine.load(EngineSource(tone))
            reach(300)
            sounds()
            // Half speed: the position moves half as fast as the clock.
            val from = engine.state.value.positionMs
            delay(1_500)
            val moved = engine.state.value.positionMs - from
            assertTrue(moved in 500L..1_000L, "moved $moved ms in 1500 ms")
            // Paused past the output release, then played.
            engine.pause()
            delay(600)
            val paused = engine.state.value.positionMs
            engine.play()
            reach(paused + 200)
            sounds()
            engine.seekTo(3_000)
            reach(3_100)
            sounds()
            // Changed while playing: pitch following the speed, slowest speed, normal speed.
            engine.setEffects(slow.copy(pitchWithSpeed = true))
            assertTrue("rubberband" !in engine.properties()["af"].orEmpty())
            engine.seekTo(1_000)
            sounds()
            engine.setEffects(slow.copy(speed = AudioEffects.MIN_SPEED))
            engine.seekTo(1_000)
            reach(1_050)
            sounds()
            engine.setEffects(AudioEffects(speed = 0.5))
            engine.seekTo(3_500)
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Ended || it is EngineEvent.Error } }
            assertTrue(event is EngineEvent.Ended, "got $event")
        }
    }

    @Test
    fun `the adaptive bass plays slowed down through a speed change, a pause and a seek`() = runBlocking {
        engineOrSkip(releaseDelayMs = 200).use { engine ->
            val bass = Wav.sine(File(dir, "bass.wav"), seconds = 6, hz = 60.0, amplitude = 20_000).absolutePath
            suspend fun plays(afterMs: Long) {
                withTimeout(10_000) { engine.state.first { it.positionMs > afterMs } }
                withTimeout(5_000) { while ((engine.level() ?: 0f) <= 0f) delay(20) }
            }
            val slow = AudioEffects(speed = 0.7, bassBoostDb = 15, adaptiveBass = true, visualizer = true)
            engine.setVolume(20)
            engine.setEffects(slow)
            val chain = engine.properties()["af"].orEmpty()
            assertTrue("rubberband" in chain && "acrossover" in chain, chain)
            engine.load(EngineSource(bass))
            plays(300)
            engine.setEffects(slow.copy(speed = 0.5))
            plays(engine.state.value.positionMs + 300)
            engine.pause()
            delay(600)
            val paused = engine.state.value.positionMs
            engine.play()
            plays(paused + 200)
            engine.seekTo(5_000)
            plays(5_100)
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Ended || it is EngineEvent.Error } }
            assertTrue(event is EngineEvent.Ended, "got $event")
        }
    }

    @Test
    fun `the debug telemetry gets mpv's messages and properties`() = runBlocking {
        val backend = MemoryBackend()
        dev.echodesktop.core.telemetry.Telemetry.backend = backend
        try {
            engineOrSkip().use { engine ->
                engine.setVolume(0)
                engine.load(EngineSource(Wav.sine(File(dir, "tone.wav"), seconds = 2).absolutePath))
                withTimeout(10_000) { engine.state.first { it.positionMs > 200 } }
                assertTrue(engine.properties()["audio-codec-name"].orEmpty().startsWith("pcm"), "got ${engine.properties()}")
                engine.load(EngineSource(File(dir, "missing.wav").absolutePath))
                withTimeout(5_000) { while (backend.lines.none { it.startsWith("mpv error") && "missing.wav" in it }) delay(20) }
            }
        } finally {
            dev.echodesktop.core.telemetry.Telemetry.backend = null
        }
    }

    @Test
    fun `a file that does not open never looks like it is playing`() = runBlocking {
        engineOrSkip().use { engine ->
            val seen = java.util.concurrent.CopyOnWriteArrayList<dev.echodesktop.core.playback.EngineState>()
            engine.load(EngineSource(File(dir, "missing.wav").absolutePath))
            val watching = launch(kotlinx.coroutines.Dispatchers.Unconfined) { engine.state.collect { seen += it } }
            withTimeout(10_000) { engine.events.first { it is EngineEvent.Error } }
            delay(200)
            watching.cancel()
            assertTrue(engine.state.value.isIdle)
            assertTrue(seen.none { !it.isPaused && !it.isBuffering && !it.isIdle }, "$seen")
        }
    }

    @Test
    fun `is paused until something is played`() = runBlocking {
        engineOrSkip().use { engine ->
            // The first property reports of mpv arrive just after start-up.
            delay(500)
            assertTrue(engine.state.value.isPaused)
            engine.setVolume(0)
            engine.load(EngineSource(Wav.sine(File(dir, "tone.wav"), seconds = 1).absolutePath))
            withTimeout(10_000) { engine.state.first { !it.isPaused } }
            Unit
        }
    }

    @Test
    fun `a pause releases the audio output and play resumes at the same place`() = runBlocking {
        engineOrSkip(releaseDelayMs = 200).use { engine ->
            engine.setVolume(0)
            engine.load(EngineSource(Wav.sine(File(dir, "tone.wav"), seconds = 4).absolutePath))
            withTimeout(10_000) { engine.state.first { it.positionMs >= 1_000 } }
            assertTrue(!engine.outputReleased)
            engine.pause()
            withTimeout(5_000) { while (!engine.outputReleased) delay(20) }
            delay(300)
            val paused = engine.state.value
            assertTrue(paused.isPaused && !paused.isIdle, "got $paused")
            // The output is mpv's null driver on both sides here; after a seek it reports its own buffer
            // (up to 200 ms) as not played yet. A real output keeps the exact position.
            assertTrue(paused.positionMs in 750L..1_800L, "got $paused")
            engine.play()
            assertTrue(!engine.outputReleased)
            delay(300)
            val resumed = engine.state.value
            assertTrue(!resumed.isPaused && resumed.positionMs - paused.positionMs in -250L..900L, "$paused then $resumed")
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Ended || it is EngineEvent.Error } }
            assertTrue(event is EngineEvent.Ended, "got $event")
        }
    }

    @Test
    fun `a short pause keeps the audio output`() = runBlocking {
        engineOrSkip(releaseDelayMs = 1_000).use { engine ->
            engine.setVolume(0)
            engine.load(EngineSource(Wav.sine(File(dir, "tone.wav"), seconds = 5).absolutePath))
            withTimeout(10_000) { engine.state.first { it.positionMs >= 200 } }
            engine.pause()
            delay(300)
            engine.play()
            delay(2_000)
            assertTrue(!engine.outputReleased)
        }
    }

    @Test
    fun `a file loaded paused does not open the audio output`() = runBlocking {
        engineOrSkip().use { engine ->
            engine.setVolume(0)
            engine.load(EngineSource(Wav.sine(File(dir, "tone.wav"), seconds = 1).absolutePath), play = false)
            assertTrue(engine.outputReleased)
            withTimeout(10_000) { engine.state.first { !it.isBuffering && !it.isIdle } }
            engine.play()
            assertTrue(!engine.outputReleased)
            val event = withTimeout(10_000) { engine.events.first { it is EngineEvent.Ended || it is EngineEvent.Error } }
            assertTrue(event is EngineEvent.Ended, "got $event")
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

    /** A stream cut in pieces that nothing can read (encrypted): mpv takes its address for a list of files and tries each of them. */
    private fun unreadablePieces(count: Int): File {
        val pieces = File(dir, "pieces").apply { mkdirs() }
        val names = (1..count).map { "piece$it.ts" }
        names.forEach { File(pieces, it).writeBytes(ByteArray(4096) { i -> (i * 31).toByte() }) }
        val lines = listOf("#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:10") + names.flatMap { listOf("#EXTINF:10.0,", it) } + listOf("#EXT-X-ENDLIST")
        return File(pieces, "list.m3u8").apply { writeText(lines.joinToString("\n", postfix = "\n")) }
    }

    @Test
    fun `an unreadable stream in pieces fails once, and not on behalf of the next one`() = runBlocking {
        engineOrSkip().use { engine ->
            val good = Wav.sine(File(dir, "tone.wav"), seconds = 1)
            engine.setVolume(0)
            val seen = java.util.concurrent.CopyOnWriteArrayList<EngineEvent>()
            val listening = launch(Dispatchers.Default) { engine.events.collect { seen += it } }
            delay(200)
            engine.load(EngineSource(unreadablePieces(200).absolutePath))
            withTimeout(10_000) { while (seen.none { it is EngineEvent.Error }) delay(1) }
            engine.load(EngineSource(good.absolutePath))
            withTimeout(10_000) { while (EngineEvent.Ended !in seen) delay(5) }
            listening.cancel()
            assertEquals(1, seen.count { it is EngineEvent.Error }, seen.toString())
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

    @Test
    fun `skipping a silence keeps the position in the song`() = skipsSilence(AudioEffects(skipSilence = true))

    @Test
    fun `skipping a silence keeps the position in a slowed song`() =
        skipsSilence(AudioEffects(speed = 0.5, skipSilence = true, bassBoostDb = 15, adaptiveBass = true))

    private fun skipsSilence(effects: AudioEffects) = runBlocking {
        engineOrSkip().use { engine ->
            // 2 s of sound, 4 s of silence, 3 s of sound.
            val wav = Wav.sine(File(dir, "gap.wav"), seconds = 9)
            java.io.RandomAccessFile(wav, "rw").use { f ->
                val second = (f.length() - 44) / 9
                f.seek(44 + 2 * second)
                f.write(ByteArray((4 * second).toInt()))
            }
            engine.setVolume(0)
            engine.setEffects(effects)
            engine.load(EngineSource(wav.absolutePath))
            var last = 0L
            withTimeout(25_000) {
                val ended = async(start = CoroutineStart.UNDISPATCHED) { engine.events.first { it is EngineEvent.Ended } }
                while (!ended.isCompleted) { last = maxOf(last, engine.state.value.positionMs); delay(20) }
            }
            assertTrue(last in 8_000L..9_300L, "last position $last")
        }
    }
}

object Wav {
    /** Writes a 16-bit mono 44.1 kHz sine wave. */
    fun sine(file: File, seconds: Int, hz: Double = 440.0, amplitude: Int = 8000): File {
        val rate = 44_100
        val samples = rate * seconds
        val data = java.nio.ByteBuffer.allocate(44 + samples * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(samples * 2)
        repeat(samples) { i -> data.putShort((Math.sin(2 * Math.PI * hz * i / rate) * amplitude).toInt().toShort()) }
        file.writeBytes(data.array())
        return file
    }
}
