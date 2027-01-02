package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.core.library.ShelfFilter.Companion.wordsOf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/** One entry of Radio Browser. Its users fill it in: the same station is often there many times, once per stream and per author. */
@Serializable
internal data class RadioStation(
    @SerialName("stationuuid") val id: String, val name: String, @SerialName("url_resolved") val address: String = "",
    val homepage: String = "", val favicon: String = "", val tags: String = "", val codec: String = "", val bitrate: Int = 0, val hls: Int = 0,
    @SerialName("countrycode") val country: String = "", @SerialName("clickcount") val clicks: Int = 0,
) {
    /** "AAC 192 kbps"; null when nothing is known. */
    val quality: String?
        get() = listOfNotNull(codec.takeIf { it.isNotBlank() && !it.equals("UNKNOWN", true) }, if (bitrate > 0) "$bitrate kbps" else null).joinToString(" ").ifEmpty { null }

    /** What the address leads to, however it is written. */
    private val stream: String = address.toHttpUrlOrNull()?.let { url ->
        val kept = url.queryParameterNames.filterNot { it.lowercase() in TRACKING || it.startsWith("utm_") }.sorted().joinToString("&") { "$it=${url.queryParameter(it)}" }
        val port = if (url.port == HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
        "${url.host}$port${url.encodedPath.trimEnd('/', ';')}?$kept"
    } ?: address

    private val plainName: List<String> = wordsOf(name.replace(SIGNS, " ")).let { words -> words.filterNot { it in TECHNICAL || it in SMALL_WORDS || BITRATE.matches(it) }.ifEmpty { words } }
    private val home = homepage.takeUnless(SiteIcons::isOfNetwork)?.toHttpUrlOrNull()?.let(::domain)
    private val source = address.toHttpUrlOrNull()?.let(::domain)

    /** Two stations of one country can have the same name: they must also share their site, or where the sound comes from. */
    private fun isSameAs(other: RadioStation): Boolean {
        if (stream == other.stream) return true
        if (plainName != other.plainName || country.isNotBlank() && other.country.isNotBlank() && !country.equals(other.country, true)) return false
        val crossed = home != null && (home == other.home || home == other.source) || source != null && source == other.home
        return crossed || source != null && source == other.source && (home == null || other.home == null)
    }

    companion object {
        private val TRACKING = setOf("id", "dist")
        private val SIGNS = Regex("[^\\p{L}\\p{M}\\p{N}]+")
        private val TECHNICAL = setOf("hifi", "midfi", "lofi", "hi", "lo", "fi", "hd", "hq", "aac", "aacp", "mp3", "ogg", "opus", "flac", "hls", "m3u8", "icecast", "stream", "metadata", "kbps", "kbit", "bose")
        private val BRACKETS = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
        private val SMALL_WORDS = setOf("d", "l", "de", "du", "des", "la", "le", "les", "the", "of")
        private val BITRATE = Regex("\\d+k(bps|bit)?")
        private val WIDE_SUFFIXES = setOf("co", "com", "net", "org", "ac", "gov", "edu")

        /** "www.example.co.uk": example.co.uk. */
        private fun domain(url: HttpUrl): String {
            val parts = url.host.split('.')
            if (parts.all { it.toIntOrNull() != null }) return url.host
            val wide = parts.size > 2 && parts.last().length == 2 && parts[parts.size - 2] in WIDE_SUFFIXES
            return parts.takeLast(if (wide) 3 else 2).joinToString(".")
        }

        /** The entries of each station together, in the order of its first one. */
        fun grouped(stations: List<RadioStation>): List<List<RadioStation>> {
            // Each entry points to an earlier one of the same station, or to itself.
            val parent = IntArray(stations.size) { it }
            fun root(i: Int): Int { var at = i; while (parent[at] != at) at = parent[at]; return at }
            fun join(a: Int, b: Int) { val (x, y) = root(a) to root(b); if (x != y) parent[maxOf(x, y)] = minOf(x, y) }
            val places = stations.indices
            places.groupBy { stations[it].stream }.values.forEach { same -> same.forEach { join(same.first(), it) } }
            places.groupBy { stations[it].plainName }.values.forEach { named ->
                for (i in named) for (j in named) if (i < j && stations[i].isSameAs(stations[j])) join(i, j)
            }
            return places.groupBy(::root).toSortedMap().values.map { group -> group.map(stations::get) }
        }

        /**
         * One track for the [entries] of a station, with all their streams, the best first. When one of them has its id
         * in [kept], the favourites and what is pinned, the track goes by it, to be recognised.
         */
        fun track(entries: List<RadioStation>, kept: Set<String> = emptySet()): Track {
            val main = entries.firstOrNull { it.id in kept } ?: entries.maxBy { it.clicks }
            // Cut in pieces (HLS), a station says neither its songs nor its adverts.
            val streams = entries.sortedWith(
                compareByDescending<RadioStation> { it.bitrate }.thenBy { it.hls }.thenByDescending { it.codec.startsWith("AAC", true) }.thenByDescending { it.address.startsWith("https:") },
            ).distinctBy { it.stream }
            // Two streams of the same quality are told apart by where they come from.
            val plain = streams.associateWith { listOfNotNull(it.quality, if (it.hls == 1) "HLS" else null).joinToString(" · ").ifEmpty { null } }
            val labels = plain.mapValues { (stream, label) ->
                if (plain.values.count { it == label } < 2) label else listOfNotNull(label, stream.address.toHttpUrlOrNull()?.host).joinToString(" · ").ifEmpty { null }
            }
            val logo = (listOf(main) + entries.sortedByDescending { it.clicks }).firstOrNull { it.favicon.isNotBlank() && !SiteIcons.isOfNetwork(it.favicon) }?.favicon
            val country = entries.firstNotNullOfOrNull { it.country.ifBlank { null } }?.let(::countryName)
            return Track(
                main.id, shownName(main.name), cover = logo?.toImageHolder(),
                subtitle = listOfNotNull(country, streams.first().quality).joinToString(" · ").ifEmpty { null },
                streamables = streams.map { Streamable.server(it.address, it.bitrate, labels.getValue(it), mapOf("hls" to "${it.hls}")) },
            )
        }

        /** Without what is said of the stream: "Harbour (hifi + metadata)". */
        private fun shownName(name: String): String = name.replace(BRACKETS) { found ->
            val words = wordsOf(found.value.replace(SIGNS, " ")).filterNot { it in TECHNICAL || BITRATE.matches(it) }
            // "(AAC 192)", but not "(98)".
            val isTechnical = words.isEmpty() || words.all { it.toIntOrNull() != null } && wordsOf(found.value.replace(SIGNS, " ")).size > words.size
            if (isTechnical) "" else found.value
        }.trim().ifEmpty { name.trim() }

        /** A station kept before its name was cleaned, or by the extension itself. */
        fun named(station: Track): Track = shownName(station.title).let { if (it == station.title) station else station.copy(title = it) }

        private fun countryName(code: String): String? =
            runCatching { Locale.Builder().setRegion(code).build().getDisplayCountry(I18n.locale) }.getOrNull()?.ifBlank { null }

        /** The pages of the extension, where each of its entries is a track of its own. */
        fun tidy(feed: Feed<Shelf>, kept: () -> Set<String>): Feed<Shelf> = Feed(feed.tabs) { tab ->
            val data = feed.getPagedData(tab)
            data.copy(pagedData = data.pagedData.map { page -> tidy(page.getOrThrow(), kept()) })
        }

        internal fun tidy(shelves: List<Shelf>, kept: Set<String>): List<Shelf> {
            val tracks = shelves.mapNotNull { (it as? Shelf.Item)?.media as? Track }
            // Those of Echo's own pages are already grouped.
            if (tracks.size < 2 || tracks.any { it.servers.size != 1 || it.subtitle != null && it.subtitle != OFFLINE }) return shelves
            val offline = tracks.filter { it.subtitle == OFFLINE }.mapTo(HashSet()) { it.id }
            val groups = grouped(tracks.map(::read).distinctBy { it.id }).associateBy { it.first().id }
            val shown = HashSet<String>()
            return shelves.mapNotNull { shelf ->
                val track = (shelf as? Shelf.Item)?.media as? Track ?: return@mapNotNull shelf
                groups[track.id]?.takeIf { shown.add(track.id) }?.let { group ->
                    val alive = group.filter { it.id !in offline }
                    if (alive.isEmpty()) track(group, kept).copy(subtitle = OFFLINE).toShelf() else track(alive, kept).toShelf()
                }
            }
        }

        /** What the extension writes under a station that did not answer the last time the service tried it. */
        private const val OFFLINE = "Last Check: Offline"

        /** Whether the icon of [site] is that of the station [name], and not of the group that owns it: a page deep in a site whose name says nothing of the station. */
        fun isOwnSite(site: String, name: String, country: String): Boolean {
            val url = site.trim().toHttpUrlOrNull() ?: return false
            if (url.encodedPath.trim('/').isEmpty()) return true
            val host = domain(url).substringBefore('.').replace("-", "")
            val places = listOfNotNull(countryName(country), runCatching { Locale.Builder().setRegion(country).build().getDisplayCountry(Locale.ENGLISH) }.getOrNull()).flatMap(::wordsOf)
            return wordsOf(name.replace(SIGNS, " ")).any { it.length >= 3 && it != "radio" && it !in places && it in host }
        }

        private fun read(track: Track): RadioStation {
            val server = track.servers.single()
            return RadioStation(
                // A page is that of one country: there, one name is one station.
                track.id, track.title, server.id, homepage = "https://page.invalid/", favicon = (track.cover as? ImageHolder.NetworkRequestImageHolder)?.request?.url.orEmpty(),
                bitrate = server.title?.substringBefore(" kbps")?.substringAfterLast(' ')?.toIntOrNull() ?: 0, hls = server.extras["hls"]?.toIntOrNull() ?: 0,
            )
        }
    }
}
