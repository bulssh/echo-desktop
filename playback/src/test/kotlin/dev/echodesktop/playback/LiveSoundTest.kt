package dev.echodesktop.playback

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.LivePiece
import dev.echodesktop.core.playback.LiveSound
import dev.echodesktop.playback.mpv.MpvEngine
import dev.echodesktop.playback.mpv.MpvLiveSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A made-up station whose sound rises by 60 Hz per second: its pitch tells which moment is heard. */
class LiveSoundTest {
    @TempDir lateinit var dir: File

    private fun sound(name: String) = javaClass.getResourceAsStream("/live/$name")!!.readBytes()

    /** Sends [sound] as a radio does: some of it at once, then little by little, with texts in between. */
    private inner class Station(sound: ByteArray, type: String, atOnce: Int, private val pauseMs: Long, private val texts: Boolean = true) : AutoCloseable {
        private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        @Volatile var connections = 0
        val url = "http://127.0.0.1:${server.localPort}/live"

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    connections++
                    thread(isDaemon = true) {
                        runCatching {
                            socket.use {
                                val head = it.getInputStream().bufferedReader()
                                val asked = texts && generateSequence { head.readLine()?.takeIf { l -> l.isNotEmpty() } }.toList().any { l -> l.startsWith("icy-metadata", true) }
                                val out = it.getOutputStream()
                                out.write("HTTP/1.0 200 OK\r\nContent-Type: $type\r\n${if (asked) "icy-metaint: 4000\r\n" else ""}\r\n".toByteArray())
                                for ((i, piece) in sound.toList().chunked(4000).withIndex()) {
                                    out.write(piece.toByteArray())
                                    if (asked && piece.size == 4000) out.write(byteArrayOf(2) + "StreamTitle='Song $i';".toByteArray().copyOf(32))
                                    out.flush()
                                    if (i * 4000 > atOnce) Thread.sleep(pauseMs)
                                }
                            }
                        }
                    }
                }
            }
        }

        override fun close() = server.close()
    }

    /** When the sound of [piece] was made, from its pitch: the distance between the moments it goes up through zero. */
    private fun madeAtMs(piece: LivePiece): Double? {
        val s = piece.samples
        val ups = (1 until s.size).filter { s[it - 1] < 0 && s[it] >= 0 }.map { it - 1 + s[it - 1] / (s[it - 1] - s[it]).toDouble() }
        if (ups.size < 10) return null
        val hz = (ups.size - 1) * LiveSound.RATE / (ups.last() - ups.first())
        // The pitch is the one of the middle of the piece.
        return (hz - 200) / 60 * 1000 - (ups.first() + ups.last()) / 2 * 1000 / LiveSound.RATE
    }

    private fun gaps(pieces: List<LivePiece>) = pieces.filter { it.samples.size >= 1000 }.mapNotNull { p -> madeAtMs(p)?.let { it - p.atMs } }.sorted()

    private fun hear(name: String, type: String, tapSize: Int = LiveTap.SIZE, joinAfterMs: Long = 0, fileSamples: Int = 600 * LiveSound.RATE, texts: Boolean = true, listenFirst: Boolean = false): List<LivePiece> {
        assumeTrue(runCatching { MpvEngine(audioOutput = "null").close() }.isSuccess, "libmpv not available")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val bytes = sound(name)
        val perSecond = bytes.size / 20
        return Station(bytes, type, perSecond * 3, 4000 * 1000L / perSecond / 4, texts).use { station ->
            StreamProxy(tapSize = tapSize).use { proxy ->
                proxy.marksAdverts = true
                MpvEngine(audioOutput = "null").use { engine ->
                    val live = MpvLiveSound(proxy, File(dir, "sound"), scope, engine::streamStart, fileSamples)
                    val source = EngineSource(proxy.register(NetworkRequest(station.url), null), isLive = true)
                    runBlocking(Dispatchers.Default) {
                        withTimeout(40_000) {
                            if (listenFirst) launch { delay(1_000); engine.load(source) } else engine.load(source)
                            while (!listenFirst && proxy.tap(source.url)?.start() == null) delay(20)
                            delay(joinAfterMs)
                            val other = async { live.listen(source).take(3).toList() }
                            live.listen(source).toList().also { other.await(); assertEquals(1, station.connections) }
                        }
                    }
                }
            }
        }.also { scope.cancel() }
    }

    private fun check(pieces: List<LivePiece>, fromMs: ClosedFloatingPointRange<Double>) {
        val gaps = gaps(pieces)
        println("first ${pieces.first().atMs}, last ${pieces.last().endMs}, gap median ${gaps[gaps.size / 2]}, from ${gaps.first()} to ${gaps.last()}")
        assertTrue(pieces.first().atMs in fromMs, "starts at ${pieces.first().atMs}")
        pieces.zipWithNext { a, b -> assertEquals(a.endMs, b.atMs, 0.1) }
        assertTrue(pieces.last().endMs > 19_500)
        assertTrue(abs(gaps[gaps.size / 2]) < 60, "${gaps[gaps.size / 2]} ms")
        assertTrue(File(dir, "sound").list()!!.isEmpty())
    }

    @Test fun `mp3 from the start`() = check(hear("rising.mp3", "audio/mpeg"), 0.0..0.0)
    @Test fun `aac from the start, in several files`() = check(hear("rising.aac", "audio/aac", fileSamples = 2 * LiveSound.RATE), 0.0..0.0)
    @Test fun `mp3 joined later`() = check(hear("rising.mp3", "audio/mpeg", tapSize = 48_000, joinAfterMs = 1_500), 500.0..19_000.0)
    @Test fun `aac joined later`() = check(hear("rising.aac", "audio/aac", tapSize = 24_000, joinAfterMs = 1_500, texts = false), 500.0..19_000.0)
    @Test fun `listening starts before the player has opened the station`() = check(hear("rising.mp3", "audio/mpeg", listenFirst = true), 0.0..0.0)
    @Test fun `opus from the start`() = check(hear("rising.opus", "application/ogg"), 0.0..0.0)

    @Test
    fun `the frames are found again after a broken place`() {
        val good = sound("rising.mp3")
        val frames = FrameClock()
        val bytes = ByteArray(1000) { -1 } + good.copyOf(100_000)
        for (at in bytes.indices step 337) frames.count(bytes, at, minOf(337, bytes.size - at))
        val (byte, ms) = frames.from(0)!!
        assertEquals(1000L, byte)
        assertEquals(0.0, ms)
        frames.forget(50_000)
        assertEquals(49_000 / 16_000.0 * 1000, frames.from(0)!!.second, 30.0)
    }

    @Test
    fun `a reader that is too late is told so`() {
        val tap = LiveTap(1000)
        tap.write(ByteArray(700) { 1 }, 0, 700)
        assertEquals(0L to 0.0, tap.start())
        val into = ByteArray(2000)
        assertEquals(700, tap.read(0, into, 0))
        assertEquals(0, tap.read(700, into, 1))
        tap.write(ByteArray(900) { 2 }, 0, 900)
        assertEquals(-1, tap.read(0, into, 0))
        assertEquals(900, tap.read(700, into, 0))
        assertTrue(into.take(900).all { it == 2.toByte() })
        assertNull(tap.start())
        tap.close()
        assertEquals(-1, tap.read(1600, into, 0))
    }

    /** A station in pieces (HLS), live: the list grows with time, and each reader opens it by itself. */
    @Test
    fun `a station in pieces`() {
        assumeTrue(runCatching { MpvEngine(audioOutput = "null").close() }.isSuccess, "libmpv not available")
        val bytes = sound("rising.ts")
        val packets = bytes.size / 188
        val pieces = (0 until 20).map { i -> bytes.copyOfRange(packets * i / 20 * 188, packets * (i + 1) / 20 * 188) }
        val began = System.nanoTime()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            val name = x.requestURI.path.trimStart('/')
            val there = (6 + (System.nanoTime() - began) / 1_000_000_000).coerceAtMost(20).toInt()
            val body = if (name == "live.m3u8") {
                val first = (there - 6).coerceAtLeast(0)
                ("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n#EXT-X-MEDIA-SEQUENCE:$first\n" + (first until there).joinToString("") { "#EXTINF:1.0,\n$it.ts\n" } + if (there == 20) "#EXT-X-ENDLIST\n" else "").toByteArray()
            } else pieces[name.removeSuffix(".ts").toInt()]
            x.sendResponseHeaders(200, body.size.toLong())
            x.responseBody.use { it.write(body) }
        }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            StreamProxy().use { proxy ->
                MpvEngine(audioOutput = "null").use { engine ->
                    val live = MpvLiveSound(proxy, File(dir, "sound"), scope, engine::streamStart)
                    val source = EngineSource("http://127.0.0.1:${server.address.port}/live.m3u8", isLive = true)
                    val heard = runBlocking(Dispatchers.Default) {
                        withTimeout(40_000) {
                            engine.load(source)
                            while (engine.state.value.positionMs < 2_500) delay(50)
                            live.listen(source).toList()
                        }
                    }
                    // The player counts from its own first piece, the third before the last one of the list.
                    val began = engine.streamStart()!! - SEGMENTS_START
                    val gaps = gaps(heard)
                    println("pieces: first ${heard.first().atMs}, last ${heard.last().endMs}, gap ${gaps[gaps.size / 2] - began * 1000}")
                    assertTrue(heard.first().atMs > 500, "${heard.first().atMs}")
                    assertTrue(abs(gaps[gaps.size / 2] - began * 1000) < 80)
                }
            }
        } finally { server.stop(0); scope.cancel() }
    }

    private companion object { /** Time of the first sound in the file of the test, as ffmpeg wrote it. */ const val SEGMENTS_START = 1.4 }
}
