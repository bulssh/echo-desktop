package dev.echodesktop.services.radio

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.Page
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Source.Companion.toSource
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.SettingList
import dev.brahmkshatriya.echo.common.settings.SettingSwitch
import dev.brahmkshatriya.echo.common.settings.Settings
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.Locale

/**
 * Radio stations of the whole world, from the Radio Browser directory.
 *
 * It has the id, the settings and the station ids of the extension of that name, so that favourite
 * stations are found again whichever of the two is used.
 */
class RadioBrowser(
    http: OkHttpClient,
    /** Translates a text of the interface. */
    private val tr: (String) -> String = { it },
    servers: List<String> = RadioBrowserApi.SERVERS,
) : ExtensionClient, HomeFeedClient, SearchFeedClient, TrackClient {
    private val api = RadioBrowserApi(http, servers)
    private val serverChoices = servers
    private var settings: Settings? = null
    @Volatile private var known: List<Country> = emptyList()

    override fun setSettings(settings: Settings) {
        this.settings = settings
    }

    private val server get() = settings?.getString(KEY_SERVER)
    private val order get() = settings?.getString(KEY_ORDER).let { key -> StationOrder.entries.find { it.key == key } ?: StationOrder.Trend }
    private val byCategory get() = settings?.getBoolean(KEY_CATEGORIES) ?: true

    private suspend fun countries(): List<Country> = known.ifEmpty { api.countries(server).also { known = it } }

    override suspend fun getSettingItems(): List<Setting> {
        // Without a connection the other settings must stay within reach.
        val countries = try { countries() } catch (_: IOException) { emptyList() }
        return listOfNotNull(
            SettingList(
                tr("Radio Browser server"), KEY_SERVER, tr("The other one is used when it does not answer"),
                serverChoices.map { it.substringAfter("://") }, serverChoices, 0,
            ),
            countries.takeIf { it.isNotEmpty() }?.let { all ->
                SettingList(tr("Default country"), KEY_COUNTRY, tr("Shown first on the home page"), all.map { it.name }, all.map { it.code })
            },
            SettingList(
                tr("Order of the stations"), KEY_ORDER, null,
                StationOrder.entries.map { tr(it.label) }, StationOrder.entries.map { it.key }, StationOrder.Trend.ordinal,
            ),
            SettingSwitch(tr("Stations by category"), KEY_CATEGORIES, tr("Groups the stations of a country by kind of programme"), true),
        )
    }

    override suspend fun loadHomeFeed(): Feed<Shelf> {
        val chosen = settings?.getString(KEY_COUNTRY)
        val (first, others) = countries().partition { it.code.equals(chosen, ignoreCase = true) }
        val categories = (first + others).map { country ->
            Shelf.Category(country.code, country.name, PagedData.Single { stationsOf(country.code) }.toFeed())
        }
        return listOf<Shelf>(Shelf.Lists.Categories("countries", tr("Countries"), categories, type = Shelf.Lists.Type.Grid)).toFeed()
    }

    private suspend fun stationsOf(country: String): List<Shelf> {
        val stations = api.stations(server, country, order)
        if (!byCategory) return stations.map { it.toTrack().toShelf() }
        val byTag = LinkedHashMap<String, MutableList<Station>>()
        stations.forEach { station -> station.kinds().forEach { byTag.getOrPut(it) { mutableListOf() }.add(station) } }
        val categories = byTag.entries.sortedByDescending { it.value.size }.map { (tag, all) ->
            val title = if (tag == NO_TAG) tr("Other stations") else tag.split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } }
            Shelf.Category(tag.replace(' ', '_'), title, PagedData.Single<Shelf> { all.map { it.toTrack().toShelf() } }.toFeed())
        }
        return listOf(Shelf.Lists.Categories("categories", tr("Categories"), categories, type = Shelf.Lists.Type.Grid))
    }

    private fun Station.kinds() = tags.split(',').map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct().ifEmpty { listOf(NO_TAG) }

    override suspend fun loadSearchFeed(query: String): Feed<Shelf> {
        val name = query.trim().take(MAX_QUERY)
        if (name.isEmpty()) return emptyList<Shelf>().toFeed()
        return PagedData.Continuous<Shelf> { key ->
            val offset = key?.toIntOrNull() ?: 0
            val (stations, more) = api.search(server, name, order, offset)
            Page(stations.map { it.toTrack().toShelf() }, "${offset + RadioBrowserApi.PAGE}".takeIf { more })
        }.toFeed()
    }

    private fun Station.toTrack() = Track(
        id = id, title = name.trim(), cover = favicon.takeIf(RadioBrowserApi::isWeb)?.toImageHolder(),
        subtitle = if (lastCheckOk == 0) tr("Did not answer at the last check") else null,
        streamables = listOf(Streamable.server(address, 0, if (bitrate > 0) "$bitrate kbps" else null, mapOf(EXTRA_HLS to "$hls"))),
    )

    override suspend fun loadTrack(track: Track, isDownload: Boolean): Track = track

    override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media {
        // Favourites come back from a file.
        if (!RadioBrowserApi.isWeb(streamable.id)) throw ClientException.NotSupported(tr("Invalid address of the station"))
        val type = if (streamable.extras[EXTRA_HLS] == "1") Streamable.SourceType.HLS else Streamable.SourceType.Progressive
        return Streamable.Media.Server(listOf(streamable.id.toSource(type = type, isLive = true)), merged = false)
    }

    override suspend fun loadFeed(track: Track): Feed<Shelf>? = null

    companion object {
        const val ID = "radio_browser"
        private const val KEY_SERVER = "radio_browser_server"
        private const val KEY_COUNTRY = "default_country_code"
        private const val KEY_ORDER = "station_order"
        private const val KEY_CATEGORIES = "show_categories"
        private const val EXTRA_HLS = "hls"
        private const val NO_TAG = "unknown"
        private const val MAX_QUERY = 200

        val metadata = Metadata(
            className = RadioBrowser::class.java.name, path = "", importType = ImportType.BuiltIn, type = ExtensionType.MUSIC,
            id = ID, name = "Radio Browser", version = "1.0.0", description = "Radio stations of the whole world", author = "Echo Desktop",
        )
    }
}
