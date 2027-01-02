package dev.echodesktop.playback

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.playback.AdAnswer
import dev.echodesktop.core.playback.AdBreaks
import dev.echodesktop.core.playback.AdFilling
import dev.echodesktop.core.playback.AdSign
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.QueueItem
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.playback.mpv.MpvEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Titles sent by a radio station, read by the real libmpv; skipped where libmpv is not installed. */
class StationTitleTest {
    @TempDir lateinit var dir: File

    /** A station: endless sound (the samples of a wav file), with a title every [every] bytes when the player asks for them. */
    private inner class Station(private val titles: List<ByteArray>, private val every: Int = 16_000) : AutoCloseable {
        private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        @Volatile var asked = false
        val url = "http://127.0.0.1:${server.localPort}/live"
        private val sound = Wav.sine(File(dir, "station.wav"), seconds = 30).readBytes()

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { socket.use(::serve) } }
                }
            }
        }

        private fun serve(socket: java.net.Socket) {
            val head = socket.getInputStream().bufferedReader()
            val request = generateSequence { head.readLine()?.takeIf { it.isNotEmpty() } }.toList()
            val wants = request.any { it.replace(" ", "").equals("icy-metadata:1", ignoreCase = true) }
            if (wants) asked = true
            val out = socket.getOutputStream()
            out.write("HTTP/1.0 200 OK\r\nContent-Type: audio/x-wav\r\nicy-name: Harbour FM\r\n${if (wants) "icy-metaint: $every\r\n" else ""}\r\n".toByteArray())
            var last = -1
            for ((i, piece) in sound.toList().chunked(every).withIndex()) {
                out.write(piece.toByteArray())
                if (!wants || piece.size < every) continue
                // libmpv reads the first dozen pieces before it plays anything, with the last title found in them.
                val index = (i / 16).coerceAtMost(titles.lastIndex)
                out.write(if (index == last) byteArrayOf(0) else block(titles[index]))
                last = index
            }
            out.flush()
            Thread.sleep(20_000)
        }

        private fun block(title: ByteArray): ByteArray {
            val text = ByteArrayOutputStream().apply { write("StreamTitle='".toByteArray()); write(title); write("';StreamUrl='';".toByteArray()) }.toByteArray()
            val size = (text.size + 15) / 16
            return byteArrayOf(size.toByte()) + text.copyOf(size * 16)
        }

        override fun close() = server.close()
    }

    private fun engineOrSkip(): MpvEngine {
        val engine = runCatching { MpvEngine(audioOutput = "null") }.getOrNull()
        assumeTrue(engine != null, "libmpv not available")
        return engine!!
    }

    private suspend fun MpvEngine.title(text: String?) = withTimeout(15_000) { streamTitle.first { it?.text == text } }

    private fun heardFrom(address: (Station) -> String): Unit = runBlocking {
        val titles = listOf("The Lanterns - Paper Boats".toByteArray(), "Zoé - L'été".toByteArray(), "Zoé - Déjà vu".toByteArray(charset("windows-1252")), "".toByteArray())
        Station(titles).use { station ->
            engineOrSkip().use { engine ->
                val url = address(station)
                engine.setVolume(0)
                engine.setEffects(AudioEffects(speed = 4.0))
                engine.load(EngineSource(url, isLive = true))
                val first = engine.title("The Lanterns - Paper Boats")!!
                assertTrue(station.asked)
                assertEquals("Harbour FM", first.station)
                assertEquals(url, first.source)
                val at = engine.state.value.positionMs
                engine.title("Zoé - L'été")
                // Everything was sent at once: the title comes with its sound, not with the download.
                val waited = engine.state.value.positionMs - at
                assertTrue(waited > 1_000, "the next title came after $waited ms")
                engine.title("Zoé - Déjà vu")
                engine.title(null)
            }
        }
        Unit
    }

    @Test
    fun `the titles of a station come with its sound`() = heardFrom { it.url }

    @Test
    fun `the relay lets the titles through`(): Unit = StreamProxy().use { proxy ->
        heardFrom { proxy.register(NetworkRequest(url = it.url, headers = mapOf("X-Test" to "1"))) }
    }

    @Test
    fun `an advert is told with its sound, and the gain leaves the volume alone`() = runBlocking {
        val ad = "';StreamUrl='';adw_ad='true';durationMilliseconds='30511';insertionType='preroll".toByteArray()
        Station(listOf("The Lanterns - Paper Boats".toByteArray(), ad, "Zoé - L'été".toByteArray())).use { station ->
            StreamProxy().use { proxy ->
                proxy.marksAdverts = true
                engineOrSkip().use { engine ->
                    engine.setVolume(50)
                    engine.setEffects(AudioEffects(speed = 4.0))
                    engine.load(EngineSource(proxy.register(NetworkRequest(station.url)), isLive = true))
                    engine.title("The Lanterns - Paper Boats")
                    val at = engine.state.value.positionMs
                    withTimeout(15_000) { engine.streamTitle.first { it?.let { said -> AdSign.of(said.text) } == AdSign(30_511) } }
                    assertTrue(engine.state.value.positionMs - at > 1_000)
                    engine.setGain(0.1)
                    // mpv's volume is cubic: a tenth of the sound is 46 % of it.
                    assertEquals(23.2, engine.properties()["volume"]!!.toDouble(), 0.1)
                    engine.title("Zoé - L'été")
                    engine.setGain(1.0)
                    assertEquals(50.0, engine.properties()["volume"]!!.toDouble(), 0.01)
                }
            }
        }
        Unit
    }

    @Test
    fun `a song is played beside the station during its adverts`() = runBlocking {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
        val song = Wav.sine(File(dir, "song.wav"), seconds = 30)
        val item = QueueItem("music", Track("song", "Paper Boats"), null)
        val settings = KeyValueStore(File(dir, "settings.json")).apply { putString(AdBreaks.KEY_ANSWER, AdAnswer.Music.key) }
        Station(listOf("The Lanterns - Paper Boats".toByteArray())).use { station ->
            engineOrSkip().use { engine ->
                engine.setVolume(100)
                engine.load(EngineSource(station.url, isLive = true))
                engine.title("The Lanterns - Paper Boats")
                val second = java.util.concurrent.atomic.AtomicReference<MpvEngine>()
                val breaks = AdBreaks(engine, settings, scope, { engineOrSkip().also { it.setVolume(100); second.set(it) } }, { listOf(AdFilling(item) { EngineSource(song.absolutePath) }) }) {}
                fun volume(of: MpvEngine?) = of?.properties()?.get("volume")?.toDouble()
                suspend fun until(what: () -> Boolean) = withTimeout(10_000) { while (!what()) delay(50) }
                breaks.toggle()
                until { volume(engine) == 0.0 && volume(second.get()) == 100.0 }
                assertTrue(second.get().state.value.positionMs > 0)
                breaks.toggle()
                until { volume(engine) == 100.0 && second.get().properties().isEmpty() }
            }
        }
        scope.cancel()
    }

    @Test
    fun `the title goes away with the station, and a file has none`() = runBlocking {
        Station(listOf("The Lanterns - Paper Boats".toByteArray())).use { station ->
            engineOrSkip().use { engine ->
                engine.setVolume(0)
                engine.load(EngineSource(station.url, isLive = true))
                engine.title("The Lanterns - Paper Boats")
                engine.load(EngineSource(Wav.sine(File(dir, "tone.wav"), seconds = 3).absolutePath))
                assertNull(engine.streamTitle.value)
                delay(1_000)
                assertNull(engine.streamTitle.value)
                // The same title again on the same station.
                engine.load(EngineSource(station.url, isLive = true))
                engine.title("The Lanterns - Paper Boats")
                engine.stop()
                delay(300)
                assertNull(engine.streamTitle.value)
            }
        }
    }

    @Test
    fun `a station that keeps sending does not keep repainting the player`() = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    server.accept().use { socket ->
                        socket.getInputStream().bufferedReader().let { head -> generateSequence { head.readLine()?.takeIf { it.isNotEmpty() } }.count() }
                        val out = socket.getOutputStream()
                        out.write("HTTP/1.0 200 OK\r\nContent-Type: audio/x-wav\r\n\r\n".toByteArray())
                        val sound = Wav.sine(File(dir, "live.wav"), seconds = 30).readBytes().toList()
                        // Some seconds in advance, then a little at a time, as a real station does.
                        val ahead = sound.size / 5
                        out.write(sound.take(ahead).toByteArray())
                        for (piece in sound.drop(ahead).chunked(sound.size / 1_200)) { out.write(piece.toByteArray()); out.flush(); Thread.sleep(25) }
                    }
                }
            }
            engineOrSkip().use { engine ->
                engine.setVolume(0)
                engine.load(EngineSource("http://127.0.0.1:${server.localPort}/live", isLive = true))
                withTimeout(15_000) { engine.state.first { it.positionMs > 0 } }
                delay(500)
                var changes = 0
                withTimeoutOrNull(3_000) { engine.state.collect { changes++ } }
                assertTrue(changes <= 8, "$changes changes in 3 s")
                assertNull(engine.state.value.durationMs)
            }
        }
    }
}
