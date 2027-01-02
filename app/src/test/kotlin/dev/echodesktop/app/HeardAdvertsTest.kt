package dev.echodesktop.app

import com.sun.net.httpserver.HttpServer
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.echodesktop.core.playback.AdBreaks
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.playback.StreamProxy
import dev.echodesktop.playback.mpv.MpvEngine
import dev.echodesktop.playback.mpv.MpvLiveSound
import dev.echodesktop.voice.StationEar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Recorded stations sent again at their pace to the real player: a report of when the sound goes down and comes back.
 * Run by hand with `ECHO_RECORDED=<folder>` of .mp3 files at 128 kbit/s. Without any sound out.
 */
@EnabledIfEnvironmentVariable(named = "ECHO_RECORDED", matches = ".+")
class HeardAdvertsTest {
    private fun play(sound: File, temp: File): List<String> {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/live") { exchange ->
            exchange.responseHeaders.add("Content-Type", "audio/mpeg")
            exchange.sendResponseHeaders(200, 0)
            try {
                val begun = System.nanoTime()
                var sent = 0L
                sound.inputStream().use { input ->
                    val piece = ByteArray(4_000)
                    while (true) {
                        val n = input.read(piece)
                        if (n < 0) break
                        exchange.responseBody.write(piece, 0, n)
                        exchange.responseBody.flush()
                        sent += n
                        val ahead = sent / 16 - BURST_MS - (System.nanoTime() - begun) / 1_000_000
                        if (ahead > 0) Thread.sleep(ahead)
                    }
                }
                Thread.sleep(BURST_MS)
            } catch (_: IOException) { } finally { exchange.close() }
        }
        server.start()
        val changes = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            StreamProxy().use { proxy ->
                MpvEngine(audioOutput = "null").use { engine ->
                    fun at() = "%.1f".format(Locale.ROOT, engine.state.value.positionMs / 1000.0)
                    val ear = StationEar(MpvLiveSound(proxy, File(temp, sound.name), scope, engine::streamStart), File("resources/common/voice"))
                    val breaks = AdBreaks(engine, KeyValueStore(File(temp, sound.name + ".json")), scope, null, { emptyList() }, ear = ear) { changes += (if (it == null) "up@" else "down@") + at() }
                    val source = EngineSource(proxy.register(NetworkRequest("http://127.0.0.1:${server.address.port}/live")), isLive = true)
                    engine.load(source)
                    breaks.listen(source)
                    val end = sound.length() / 16 - 1_000
                    val until = System.nanoTime() + (end + 15_000) * 1_000_000
                    while (engine.state.value.positionMs < end && System.nanoTime() < until) Thread.sleep(200)
                    changes += "end@" + at()
                }
            }
        } finally { scope.cancel(); server.stop(0) }
        return changes
    }

    @Test
    fun replay(@TempDir temp: File) {
        val pool = Executors.newFixedThreadPool(4)
        File(System.getenv("ECHO_RECORDED")).listFiles()!!.filter { it.extension == "mp3" }.sorted()
            .map { pool.submit { println("@@HEARD ${it.name}: ${play(it, temp)}") } }.forEach { it.get() }
        pool.shutdown()
    }

    private companion object { const val BURST_MS = 5_000L }
}
