package dev.echodesktop.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.player.ExpressiveNowPlaying
import dev.echodesktop.app.ui.player.StationTab
import dev.echodesktop.app.ui.player.stationTab
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.security.KeyFileCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.skia.EncodedImageFormat
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread

/**
 * The whole chain on a made-up station, with real models that are not in the repository: ECHO_STATION_SOUND is an MP3 at
 * 128 kbps, ECHO_SUBTITLES the folder of the models as Echo keeps it, ECHO_SUBTITLES_OUT the folder of the pictures.
 * ECHO_STATION_BURST is how many seconds the station sends at once.
 */
class SubtitlesTry {
    private fun station(sound: ByteArray, burstS: Double): String {
        val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (true) {
                val socket = server.accept()
                thread(isDaemon = true) {
                    runCatching {
                        socket.use {
                            val head = it.getInputStream().bufferedReader()
                            generateSequence { head.readLine()?.takeIf { l -> l.isNotEmpty() } }.count()
                            val out = it.getOutputStream()
                            out.write("HTTP/1.0 200 OK\r\nContent-Type: audio/mpeg\r\n\r\n".toByteArray())
                            val start = System.nanoTime()
                            for (at in sound.indices step PIECE) {
                                val due = at / RATE - burstS
                                (due - (System.nanoTime() - start) / 1e9).let { s -> if (s > 0) Thread.sleep((s * 1000).toLong()) }
                                out.write(sound, at, minOf(PIECE, sound.size - at)); out.flush()
                            }
                            Thread.sleep(5_000)
                        }
                    }
                }
            }
        }
        return "http://127.0.0.1:${server.localPort}/live"
    }

    @Test
    fun `a station with subtitles`() {
        val env = System.getenv()
        assumeTrue(env["ECHO_STATION_SOUND"] != null)
        env["ECHO_ONNX_DIR"]?.let { System.setProperty("onnxruntime.native.path", it) }
        val out = File(env.getValue("ECHO_SUBTITLES_OUT")).apply { mkdirs() }
        val root = Files.createTempDirectory("echo-subtitles").toFile()
        val paths = AppPaths(File(root, "data"), File(root, "music").apply { mkdirs() }).create()
        Files.createSymbolicLink(File(paths.root, "subtitles").toPath(), File(env.getValue("ECHO_SUBTITLES")).toPath())
        val container = AppContainer(paths, KeyFileCipher(File(paths.settings, "data.key")), audioOutput = "null", moreExtensions = listOf(SampleRadio.source))
        container.start(addExtensions = false)
        Thread.sleep(3_000)
        SampleRadio.sound = station(File(env.getValue("ECHO_STATION_SOUND")).readBytes(), env["ECHO_STATION_BURST"]?.toDouble() ?: 4.0)
        val player = container.player!!
        val captions = container.stationCaptions!!
        env["ECHO_SUBTITLES_TO"]?.let { captions.setTranslation(it) }
        player.play(SampleRadio.ID, SampleRadio.stations)
        while (player.state.value.current == null) Thread.sleep(20)
        Thread.sleep((env["ECHO_JOIN_MS"] ?: "0").toLong())
        captions.setLanguage(dev.echodesktop.app.captions.SpokenLanguage.of(env["ECHO_SUBTITLES_LANGUAGE"] ?: "fr")!!)
        // When each word could be shown, next to when it is heard.
        val late = ArrayList<Long>()
        val seen = HashSet<Long>()
        var written = ""
        val watching = container.scope.launch(Dispatchers.Default) {
            val clock = dev.echodesktop.app.ui.player.StationClock { player.engineState.value.run { Triple(positionMs, isPaused || isBuffering, System.nanoTime()) } }
            launch { while (true) { clock.now(); kotlinx.coroutines.delay(50) } }
            captions.said.collect { all -> written = all.lines.joinToString(" ") { it.text }; val now = clock.now(); all.lines.forEach { l -> l.words.forEach { if (seen.add(it.atMs)) late += now - it.atMs } } }
        }
        env["ECHO_UI_LANGUAGE"]?.let(dev.echodesktop.app.i18n.I18n::select)
        Snapshot.withMutableSnapshot { stationTab = StationTab.Subtitles }
        val scale = env["ECHO_SCALE"]?.toInt() ?: 1
        for ((name, w, h) in listOf(Triple("large", 1280, 800), Triple("narrow", 480, 800))) {
            val scene = onWindow { ImageComposeScene(w * scale, h * scale, Density(scale.toFloat())) { EchoTheme(ThemeStore(container.settings.app).settings.value, true) { CompositionLocalProvider(dev.echodesktop.app.ui.player.LocalStationCaptions provides captions) { ExpressiveNowPlaying(player, {}, false, {}, {}, {}, false, true) } } } }
            val start = System.nanoTime()
            val seconds = (env["ECHO_SECONDS"] ?: "20").toInt()
            var i = 0
            while ((System.nanoTime() - start) / 1e9 < seconds) {
                Thread.sleep(200)
                val image = onWindow { scene.render(System.nanoTime() - start) }
                if (++i % 25 == 0) File(out, "$name-${i / 5}s.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            onWindow { scene.close() }
        }
        watching.cancel()
        late.sort()
        println("WRITTEN $written")
        println("MEASURE ${late.size} words; ready after they are heard (ms, below 0 is before): median ${late[late.size / 2]}, 9 of 10 under ${late[late.size * 9 / 10]}, worst ${late.last()}")
        container.close()
    }

    private fun <T> onWindow(block: () -> T): T = java.util.concurrent.CompletableFuture<T>().also { f -> javax.swing.SwingUtilities.invokeLater { runCatching(block).fold(f::complete, f::completeExceptionally) } }.get()

    private companion object { const val PIECE = 1600; const val RATE = 16_000.0 }
}
