package dev.echodesktop.playback

import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.OnAirSong
import dev.echodesktop.playback.mpv.MpvEngine
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

/**
 * What real stations send, and how it is read: a report, not a check, since they change all the time. Run by hand with
 * `ECHO_REAL_STATIONS=<number of stations>`; the list is that of Radio Browser, most listened to first.
 */
@EnabledIfEnvironmentVariable(named = "ECHO_REAL_STATIONS", matches = "\\d+")
class RealStationsTest {
    private fun JsonElement.text(name: String) = jsonObject[name]?.jsonPrimitive?.content.orEmpty()

    @Test
    fun report() = runBlocking {
        val wanted = System.getenv("ECHO_REAL_STATIONS").toInt()
        val address = "https://de1.api.radio-browser.info/json/stations/search?order=clickcount&reverse=true&hidebroken=true&limit=${wanted / 3}"
        val stations = listOf("&hls=0", "&countrycode=FR", "&codec=OGG").flatMap { filter ->
            OkHttpClient().newCall(Request.Builder().url(address + filter).header("User-Agent", "EchoDesktop").build()).execute().use {
                Json.parseToJsonElement(it.body.string()).jsonArray.toList()
            }
        }
        for (station in stations) {
            val name = station.text("name").trim()
            val said = MpvEngine(audioOutput = "null").use { engine ->
                engine.setVolume(0)
                engine.load(EngineSource(station.text("url_resolved"), isLive = true))
                withTimeoutOrNull(9_000) { engine.streamTitle.first { it != null } }
            }
            val song = said?.let { OnAirSong.parse(it.text, listOf(name, it.station)) }
            println("@@STATION $name | ${station.text("codec")} hls=${station.text("hls")} | sent: ${said?.text} | artist: ${song?.artist} | title: ${song?.title}")
        }
    }

    /**
     * Whether each station plays as well through the relay as directly, and what the adverts announced do to the sound:
     * moments of the sound, in seconds, at which it goes down and comes back. Without any sound out.
     */
    @Test
    fun adverts() {
        val wanted = System.getenv("ECHO_REAL_STATIONS").toInt()
        val seconds = System.getenv("ECHO_REAL_SECONDS")?.toLongOrNull() ?: 75
        val folder = java.nio.file.Files.createTempDirectory("echo-adverts").toFile()
        val address = "https://de1.api.radio-browser.info/json/stations/search?order=clickcount&reverse=true&hidebroken=true"
        fun search(filter: String) = OkHttpClient().newCall(Request.Builder().url(address + filter).header("User-Agent", "EchoDesktop").build()).execute().use {
            Json.parseToJsonElement(it.body.string()).jsonArray.toList()
        }
        val named = listOf("NRJ", "Nostalgie", "Rire", "Europe 1", "Europe 2", "RFM", "Nova", "BFM", "Hit West", "Radio FG").flatMap { search("&countrycode=FR&limit=1&name=" + it.replace(" ", "%20")) }
        val stations = (named + search("&limit=$wanted") + search("&countrycode=FR&limit=$wanted")).distinctBy { it.text("url_resolved") }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(12)
        stations.map { station ->
            pool.submit {
                val name = station.text("name").trim()
                val url = station.text("url_resolved")
                fun loads(engine: MpvEngine) = runBlocking { withTimeoutOrNull(15_000) { engine.state.first { it.positionMs > 200 } } } != null
                val changes = java.util.concurrent.CopyOnWriteArrayList<String>()
                val relayed = StreamProxy().use { proxy ->
                    proxy.marksAdverts = true
                    MpvEngine(audioOutput = "null").use { engine ->
                        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default + kotlinx.coroutines.SupervisorJob())
                        fun at() = "%.1f".format(java.util.Locale.ROOT, engine.state.value.positionMs / 1000.0)
                        val settings = dev.echodesktop.core.settings.KeyValueStore(java.io.File(folder, "${url.hashCode()}.json"))
                        val breaks = dev.echodesktop.core.playback.AdBreaks(engine, settings, scope, null, { emptyList() }) { changes += (if (it == null) "up@" else "down@") + at() }
                        scope.launch {
                            engine.streamTitle.collect { said -> if (said != null) { val sign = dev.echodesktop.core.playback.AdSign.of(said.text); if (sign != null) changes += "ad(${sign.lengthMs})"; breaks.onTitle(sign, null) } }
                        }
                        engine.setVolume(0)
                        val list = listOf(".m3u8", ".pls", ".m3u").any { it in url } || station.text("hls") == "1"
                        engine.load(EngineSource(if (station.text("hls") == "1") url else proxy.register(dev.brahmkshatriya.echo.common.models.NetworkRequest(url)), isLive = true))
                        val ok = loads(engine)
                        if (ok) Thread.sleep(seconds * 1_000)
                        scope.cancel()
                        "$ok${if (list) " (list)" else ""} ${at()}s"
                    }
                }
                // Afterwards: a station gives its opening advert once, to the first who connects.
                val direct = MpvEngine(audioOutput = "null").use { it.setVolume(0); it.load(EngineSource(url, isLive = true)); loads(it) }
                println("@@ADVERTS ${if (!relayed.startsWith("$direct")) "DIFFERENT " else ""}$name | direct $direct | relay $relayed | $changes")
            }
        }.forEach { it.get() }
        pool.shutdown()
    }
}
