package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.library.ShelfFilter
import dev.echodesktop.core.library.ShelfFilter.Companion.wordsOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * One search for the countries, the categories and the stations of Radio Browser: "jazz", "france" or "jazz france".
 * Its extension only looks for the name of stations; the rest is asked here, to the same public service. The stations
 * are written as the extension writes them, since it is the one that plays them.
 */
class RadioSearch(
    http: OkHttpClient, private val servers: List<String> = SERVERS,
    /** Ids of the favourites and of what is pinned. Read on a background thread. */
    private val kept: () -> Set<String> = { emptySet() },
) {
    private val client = http.newBuilder().callTimeout(TIMEOUT_S, TimeUnit.SECONDS).build()

    @Serializable
    private data class Tag(val name: String, @SerialName("stationcount") val stations: Int = 0)

    /** [countries] are those of the home page of the extension, each with its code and its page. */
    suspend fun find(query: String, countries: List<Shelf.Category>): List<Shelf> = coroutineScope {
        val words = placeWords(query)
        if (words.isEmpty()) return@coroutineScope emptyList()
        val country = countries.mapNotNull { c -> namesOf(c).map(::placeWords).filter { it.isNotEmpty() && words.containsAll(it) }.maxByOrNull { it.size }?.let { c to it } }
            .maxByOrNull { it.second.size }
        val rest = country?.let { words - it.second.toSet() }.orEmpty()
        // "radio france" or "france inter": the name of the country can be a part of the name of the station.
        val named = async { attempt { stations("name" to query.trim()) } }
        val inCountry = country?.let { (c, _) ->
            if (rest.isEmpty()) listOf(async { attempt { stations("countrycode" to c.id) } })
            else listOf("tag", "name").map { field -> async { attempt { stations(field to rest.joinToString(" "), "countrycode" to c.id) } } }
        }.orEmpty()
        val tagged = if (country != null) null else async { attempt { stations("tag" to query.trim().lowercase()) } }
        val tags = if (rest.isNotEmpty()) null else async { attempt { tags(query.trim().lowercase()) } }

        val answers = listOf(named) + inCountry + listOfNotNull(tagged)
        val found = answers.map { it.await() }
        // Part of the answers is better than none, but a service that is out of reach must be told.
        if (found.all { it.isFailure }) found.first().getOrThrow()
        val lists = found.map { it.getOrNull().orEmpty() }
        val stations = (if (rest.isEmpty()) lists else lists.drop(1) + lists.take(1)).flatten().distinctBy { it.id }.filter { it.address.isNotBlank() }
            // "france inter": those with this name come before those of the country with "inter" somewhere.
            .sortedByDescending { placeWords(it.name).containsAll(words) }

        val near = tags?.await()?.getOrNull().orEmpty()
        val categories = if (country == null || rest.isEmpty()) near.map { category(it.name, null) } else {
            val wanted = ShelfFilter(rest.joinToString(" "))
            lists[1].flatMap { it.tags.split(',') }.map { it.trim() }.filter { it.isNotEmpty() && wanted.matches(it) }
                .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(MOST_TAGS).map { category(it.key, country.first) }
        }
        val filter = ShelfFilter(query)
        val places = if (country != null && rest.isNotEmpty()) listOf(country.first) else countries.filter { c -> namesOf(c).any(filter::matches) }
        // The name of a station, unless it is above all a style: that station is what is looked for.
        val isStation = (country == null || rest.isNotEmpty()) && stations.any { placeWords(it.name) == words } && near.none { it.name.equals(query.trim(), true) && it.stations >= WIDE_TAG }
        val shelves = listOfNotNull(
            places.takeIf { it.isNotEmpty() }?.let { Shelf.Lists.Categories(COUNTRIES, tr("Countries"), it, type = Shelf.Lists.Type.Grid) },
            categories.takeIf { it.isNotEmpty() }?.let { Shelf.Lists.Categories(CATEGORIES, tr("Categories"), it, type = Shelf.Lists.Type.Grid) },
            stations.takeIf { it.isNotEmpty() }?.let { list -> Shelf.Lists.Tracks("stations", tr("Stations"), tracks(list), type = Shelf.Lists.Type.Grid) },
        )
        if (isStation) shelves.sortedByDescending { it is Shelf.Lists.Tracks } else shelves
    }

    /** As the service writes it, in the language of the interface and in English: "Germany", "Allemagne". */
    private fun namesOf(country: Shelf.Category): List<String> {
        val here = Locale.Builder().runCatching { setRegion(country.id).build() }.getOrNull() ?: return listOf(country.title)
        return listOf(country.title, here.getDisplayCountry(I18n.locale), here.getDisplayCountry(Locale.ENGLISH)).distinct()
    }

    /** "États-Unis" is also typed "etats unis". */
    private fun placeWords(text: String) = wordsOf(text.replace(DASHES, " "))

    private fun category(tag: String, country: Shelf.Category?): Shelf.Category {
        val title = tag.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }
        val feed = PagedData.Single<Shelf> {
            stations("tag" to tag, "tagExact" to "true", "countrycode" to country?.id.orEmpty(), limit = MOST_IN_CATEGORY)
                .filter { it.address.isNotBlank() }.let(::tracks).map { it.toShelf() }
        }.toFeed()
        return Shelf.Category("tag:$tag:${country?.id.orEmpty()}", if (country == null) title else "$title · ${country.title}", feed)
    }

    /** Each station once. */
    private fun tracks(stations: List<RadioStation>): List<Track> = kept().let { ids -> RadioStation.grouped(stations).map { RadioStation.track(it, ids) } }

    /** Where the logo of a station can be: addresses of pictures, then sites. */
    class Leads(val logos: List<String>, val sites: List<String>)

    /** What all the entries of the station [id] say. Throws if the service does not answer. */
    suspend fun leads(id: String): Leads {
        val station = json.decodeFromString<List<RadioStation>>(ask("json/stations/byuuid/$id")).firstOrNull() ?: return Leads(emptyList(), emptyList())
        val near = stations("name" to station.name.trim(), "countrycode" to station.country)
        val all = RadioStation.grouped((listOf(station) + near).distinctBy { it.id }).first { group -> group.any { it.id == id } }.sortedByDescending { it.clicks }
        return Leads(all.map { it.favicon }.filter { it.isNotBlank() }.distinct(), all.map { it.homepage }.filter { RadioStation.isOwnSite(it, station.name, station.country) }.distinct())
    }

    private suspend fun stations(vararg wanted: Pair<String, String>, limit: Int = MOST_STATIONS): List<RadioStation> =
        ask("json/stations/search", *wanted, "order" to "clickcount", "reverse" to "true", "hidebroken" to "true", "limit" to "$limit").let { json.decodeFromString(it) }

    private suspend fun tags(text: String): List<Tag> =
        json.decodeFromString<List<Tag>>(ask("json/tags/$text", "order" to "stationcount", "reverse" to "true", "hidebroken" to "true", "limit" to "$MOST_TAGS"))

    private suspend fun ask(path: String, vararg parameters: Pair<String, String>): String {
        var failure: IOException? = null
        for (server in servers) {
            val url = server.toHttpUrl().newBuilder().apply { path.split('/').forEach { addPathSegment(it) } }
                .apply { parameters.forEach { (name, value) -> if (value.isNotEmpty()) addQueryParameter(name, value) } }.build()
            try {
                return runInterruptible(Dispatchers.IO) {
                    client.newCall(Request.Builder().url(url).header("User-Agent", "EchoDesktop/${AppInfo.VERSION}").build()).execute().use { r ->
                        if (!r.isSuccessful) throw IOException("Radio Browser answered ${r.code}")
                        r.peekBody(MAX_BYTES).string()
                    }
                }
            } catch (e: IOException) {
                failure = e
            }
        }
        throw failure ?: IOException("No server")
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        /** Id of the extension whose stations these are. */
        const val EXTENSION = "radio_browser"
        const val COUNTRIES = "countries"
        const val CATEGORIES = "categories"
        private val SERVERS = listOf("https://de1.api.radio-browser.info", "https://de2.api.radio-browser.info")
        private val json = Json { ignoreUnknownKeys = true }
        private val DASHES = Regex("[\\p{Pd}'\u2019]")
        private const val TIMEOUT_S = 12L
        private const val MAX_BYTES = 4L * 1024 * 1024
        private const val MOST_STATIONS = 60
        private const val MOST_IN_CATEGORY = 300
        private const val MOST_TAGS = 12
        private const val WIDE_TAG = 20
    }
}
