package dev.echodesktop.services.radio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.slf4j.LoggerFactory
import java.io.IOException

@Serializable
internal data class Country(val name: String = "", @SerialName("iso_3166_1") val code: String = "")

@Serializable
internal data class Station(
    @SerialName("stationuuid") val id: String,
    val name: String = "",
    @SerialName("url_resolved") val address: String = "",
    val favicon: String = "",
    val tags: String = "",
    val bitrate: Int = 0,
    val hls: Int = 0,
    @SerialName("lastcheckok") val lastCheckOk: Int = 1,
)

/** How a list of stations is sorted: counts from the highest, names from A. */
internal enum class StationOrder(val key: String, val label: String, val highestFirst: Boolean) {
    Name("name", "Name", false),
    Votes("votes", "Votes", true),
    Clicks("clickcount", "Number of plays", true),
    Trend("clicktrend", "Trending", true),
    Changed("changetimestamp", "Recently changed", true),
}

/** Radio Browser (https://www.radio-browser.info): a free directory of stations, without key nor account. */
internal class RadioBrowserApi(private val http: OkHttpClient, private val servers: List<String>) {
    private val log = LoggerFactory.getLogger(RadioBrowserApi::class.java)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    suspend fun countries(server: String?): List<Country> =
        ask(server, ListSerializer(Country.serializer())) { addPathSegments("json/countries") }
            .filter { it.code.length == 2 && it.name.isNotBlank() }.distinctBy { it.code.lowercase() }.sortedBy { it.name }

    suspend fun stations(server: String?, country: String, order: StationOrder): List<Station> =
        ask(server, ListSerializer(Station.serializer())) {
            addPathSegments("json/stations/bycountrycodeexact").addPathSegment(country).sorted(order)
        }.playable()

    /** One page of a search by name; the raw size tells whether another one follows. */
    suspend fun search(server: String?, name: String, order: StationOrder, offset: Int): Pair<List<Station>, Boolean> {
        val found = ask(server, ListSerializer(Station.serializer())) {
            addPathSegments("json/stations/search").addQueryParameter("name", name).sorted(order)
                .addQueryParameter("limit", "$PAGE").addQueryParameter("offset", "$offset")
        }
        return found.playable() to (found.size == PAGE)
    }

    private fun HttpUrl.Builder.sorted(order: StationOrder) =
        addQueryParameter("order", order.key).addQueryParameter("reverse", "${order.highestFirst}")

    /** Anyone can add a station: only web addresses are kept. */
    private fun List<Station>.playable() = filter { it.name.isNotBlank() && isWeb(it.address) }

    /** Asks [preferred], then the other servers when it does not answer. */
    private suspend fun <T> ask(preferred: String?, type: DeserializationStrategy<T>, address: HttpUrl.Builder.() -> HttpUrl.Builder): T {
        var failure: IOException? = null
        for (server in (listOfNotNull(preferred?.takeIf { it in servers }) + servers).distinct()) {
            try {
                return runInterruptible(Dispatchers.IO) { get(server.toHttpUrl().newBuilder().address().build(), type) }
            } catch (e: IOException) {
                log.warn("Radio Browser: {} did not answer: {}", server, e.toString())
                failure?.let(e::addSuppressed)
                failure = e
            }
        }
        throw failure ?: IOException("No Radio Browser server")
    }

    private fun <T> get(url: HttpUrl, type: DeserializationStrategy<T>): T {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept", "application/json").build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} from ${url.host}")
            try {
                json.decodeFromString(type, response.body.string())
            } catch (e: SerializationException) {
                throw IOException("Unreadable answer from ${url.host}", e)
            }
        }
    }

    companion object {
        const val PAGE = 100
        const val USER_AGENT = "EchoDesktop"
        val SERVERS = listOf("https://de1.api.radio-browser.info", "https://de2.api.radio-browser.info")

        fun isWeb(address: String) = address.startsWith("https://", true) || address.startsWith("http://", true)
    }
}
