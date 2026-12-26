package dev.echodesktop.playback

import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.OnAirSong
import dev.echodesktop.playback.mpv.MpvEngine
import kotlinx.coroutines.flow.first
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
}
