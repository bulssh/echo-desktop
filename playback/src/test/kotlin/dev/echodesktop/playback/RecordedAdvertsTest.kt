package dev.echodesktop.playback

import com.sun.net.httpserver.HttpServer
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.echodesktop.core.playback.AdBreaks
import dev.echodesktop.core.playback.AdSign
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.playback.mpv.MpvEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Adverts recorded on real stations, sent again as the station sent them: a report of when the sound goes down and comes
 * back, next to when it should. Run by hand with `ECHO_REPLAY=<folder>`, which holds `said.jsonl` (what the stations said,
 * with the place of each text in the sound) and the `.audio` files. Without any sound out.
 */
@EnabledIfEnvironmentVariable(named = "ECHO_REPLAY", matches = ".+")
class RecordedAdvertsTest {
    private class Said(val at: Long, val text: String)
    private class Connection(val station: String, val soundAt: Long, val kbps: Int, val type: String) { val said = ArrayList<Said>() }
    private class Case(val from: Connection, val advert: Said, val sign: AdSign) {
        val bytesPerSecond = from.kbps * 125L
        val start = (advert.at - BEFORE_S * bytesPerSecond).coerceAtLeast(0)
        val expected = (advert.at - start).toDouble() / bytesPerSecond
        val seconds = expected + (sign.lengthMs ?: 30_000) / 1000.0 + AFTER_S
    }

    private fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.content

    private fun connections(folder: File): List<Connection> {
        val all = ArrayList<Connection>()
        val headers = HashMap<String, JsonObject>()
        val open = HashMap<String, Connection>()
        File(folder, "said.jsonl").forEachLine { line ->
            val one = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEachLine
            val station = one.text("station") ?: return@forEachLine
            (one["headers"] as? JsonObject)?.let { found -> headers[station] = JsonObject(found.mapKeys { it.key.lowercase() }); open.remove(station) }
            one.text("sound_at")?.let { at ->
                val said = headers[station]
                val kbps = said?.text("icy-br")?.let { Regex("\\d+").find(it)?.value?.toInt() } ?: 128
                open[station] = Connection(station, at.toLong(), kbps, said?.text("content-type") ?: "audio/mpeg").also { all += it }
            }
            one.text("icy")?.let { text -> open[station]?.said?.add(Said(one.text("bytes")!!.toLong(), text)) }
        }
        return all
    }

    /** The sound from a little before the advert, with its texts at their places, at the pace of a station. */
    private fun send(case: Case, sound: RandomAccessFile, out: java.io.OutputStream) {
        // A station says at once what is on air to whoever connects.
        val texts = ArrayDeque(listOfNotNull(case.from.said.lastOrNull { it.at < case.start }) + case.from.said.filter { it.at >= case.start })
        sound.seek(case.from.soundAt + case.start)
        val piece = ByteArray(EVERY)
        val begun = System.nanoTime()
        var sent = 0L
        while (sent < (case.seconds + 10) * case.bytesPerSecond) {
            if (sound.read(piece) < EVERY) return
            out.write(piece)
            sent += EVERY
            var text: String? = null
            if (texts.isNotEmpty() && texts.first().at <= case.start + sent) text = texts.removeFirst().text
            val bytes = text.orEmpty().toByteArray().let { it.copyOf(minOf((it.size + 15) / 16, 255) * 16) }
            out.write(bytes.size / 16)
            out.write(bytes)
            out.flush()
            val aheadMs = (sent / case.bytesPerSecond.toDouble() - BURST_S) * 1000 - (System.nanoTime() - begun) / 1e6
            if (aheadMs > 0) Thread.sleep(aheadMs.toLong())
        }
    }

    private fun play(case: Case, sound: File, settings: KeyValueStore): List<String> {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/live") { exchange ->
            exchange.responseHeaders.add("Content-Type", case.from.type)
            exchange.responseHeaders.add("icy-metaint", "$EVERY")
            exchange.sendResponseHeaders(200, 0)
            try { RandomAccessFile(sound, "r").use { send(case, it, exchange.responseBody) } } catch (_: IOException) { } finally { exchange.close() }
        }
        server.start()
        val changes = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            StreamProxy().use { proxy ->
                proxy.marksAdverts = true
                MpvEngine(audioOutput = "null").use { engine ->
                    fun at() = "%.1f".format(Locale.ROOT, engine.state.value.positionMs / 1000.0)
                    val breaks = AdBreaks(engine, settings, scope, null, { emptyList() }) { changes += (if (it == null) "up@" else "down@") + at() }
                    scope.launch { engine.streamTitle.collect { said -> if (said != null) breaks.onTitle(AdSign.of(said.text), null) } }
                    engine.setVolume(0)
                    engine.load(EngineSource(proxy.register(NetworkRequest("http://127.0.0.1:${server.address.port}/live")), isLive = true))
                    val until = System.nanoTime() + ((case.seconds + 10) * 1e9).toLong()
                    while (engine.state.value.positionMs < case.seconds * 1000 && System.nanoTime() < until) Thread.sleep(200)
                    changes += "end@" + at()
                }
            }
        } finally { scope.cancel(); server.stop(0) }
        return changes
    }

    @Test
    fun replay(@TempDir temp: File) {
        val folder = File(System.getenv("ECHO_REPLAY"))
        val cases = connections(folder).flatMap { one ->
            one.said.mapNotNull { said -> AdSign.inBlock(said.text)?.let { Case(one, said, it) } }
        }
        println("@@REPLAY ${cases.size} adverts in the recorded sound: ${cases.groupingBy { it.from.station }.eachCount()}")
        // Some of each station, those with a length first.
        val chosen = cases.groupBy { it.from.station }.values.flatMap { of -> of.sortedBy { it.sign.lengthMs == null }.take(PER_STATION) }
        val pool = Executors.newFixedThreadPool(8)
        chosen.mapIndexed { i, case ->
            pool.submit {
                val sound = File(folder, case.from.station.replace(Regex("(?U)\\W+"), "_") + ".audio")
                val changes = if (sound.exists()) play(case, sound, KeyValueStore(File(temp, "$i.json"))) else listOf("no file ${sound.name}")
                val next = case.from.said.firstOrNull { it.at > case.advert.at }?.let { (it.at - case.advert.at).toDouble() / case.bytesPerSecond }
                fun Double?.short() = this?.let { "%.1f".format(Locale.ROOT, it) }
                println("@@REPLAY ${case.from.station} ${case.from.kbps}k | advert at ${case.expected.short()} for ${case.sign.lengthMs} ms, next text ${next.short()} s after | $changes")
            }
        }.forEach { it.get() }
        pool.shutdown()
    }

    private companion object {
        const val EVERY = 4096
        const val BEFORE_S = 12
        const val AFTER_S = 8
        const val BURST_S = 4
        const val PER_STATION = 4
    }
}
