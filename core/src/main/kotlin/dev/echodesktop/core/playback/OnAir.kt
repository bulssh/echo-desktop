package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.playback.mix.TrackFeatures
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File

/** What a live stream says about itself, as sent: [text] is the current song or anything else, [station] its own name. */
data class StreamTitle(val source: String, val text: String, val station: String? = null)

/** The song that a station announces. */
@Serializable
data class OnAirSong(
    /** As announced, once cleaned: it tells one song from the next. */
    val text: String,
    val title: String,
    /** Null when the text could not be split: [title] is then the whole of it. */
    val artist: String? = null,
    val cover: ImageHolder? = null,
) {
    /** Words to look for the song with. */
    val query: String get() = listOfNotNull(artist, title).joinToString(" ")

    /**
     * This song with what a music service knows of it: the cover, the usual spelling (many stations write in capitals),
     * and the right order, since some send the title first. Unchanged when no candidate is the same song.
     */
    fun completedWith(candidates: List<Track>): OnAirSong {
        val artist = artist ?: return this
        fun find(by: String, name: String): Track? {
            val names = TrackFeatures.artistNames(listOf(by))
            val wanted = TrackFeatures.normalizeTitle(name)
            return candidates.filter { track ->
                TrackFeatures.normalizeTitle(track.title) == wanted && TrackFeatures.artistNames(track.artists.map { it.name }).any(names::contains)
            }.let { same -> same.firstOrNull { it.cover != null } ?: same.firstOrNull() }
        }
        val straight = find(artist, title)
        val found = straight ?: find(title, artist) ?: return this
        val (by, name) = if (straight != null) artist to title else title to artist
        val knownArtist = found.artists.joinToString(", ") { it.name }
        return copy(
            title = found.title.takeIf { sameWords(it, name) } ?: name,
            artist = knownArtist.takeIf { sameWords(it, by) } ?: by,
            cover = found.cover,
        )
    }

    companion object {
        private val SEPARATOR = Regex("\\s+[-–—]\\s+")
        private val BLANKS = Regex("[\\s\\p{Cntrl}]+")
        /** Some networks add fields for their own players: `Artist - text="Title" song_spot="M" …`. */
        private val FIELDS = Regex("^(.*?)[\\s-]*\\btext=\"([^\"]*)\".*$")
        /** Number of the song, at the end of its title. */
        private val REFERENCE = Regex("\\s*§\\d+\\s*$")
        private val ADDRESS = Regex("^(https?://|www\\.)\\S+$", RegexOption.IGNORE_CASE)
        private val ENTITIES = mapOf("&quot;" to "\"", "&apos;" to "'", "&#39;" to "'", "&#039;" to "'", "&lt;" to "<", "&gt;" to ">", "&amp;" to "&")
        private const val MAX_LENGTH = 300

        /** Texts sent between two songs, or by a station that has nothing to say. */
        private val NOTHING = setOf(
            "unknown", "unknown unknown", "unknown artist", "unknown artist unknown title", "untitled", "no title", "n a", "null", "undefined",
            "live", "on air", "airtime", "stream", "default", "advertisement", "advertisements", "advert", "adbreak", "ad break", "ads",
            "commercial", "commercial break", "publicite", "pub", "werbung", "publicidad", "pubblicita", "jingle", "station id",
        )

        /** Numbers of a broadcast system, sent in place of the names. */
        private val CODES = Regex("(\\p{L}+_)?\\d{5,}(\\D+\\d{5,})*|(\\d+) - \\3")

        /** Words that a station adds to its name or leaves out. */
        private val EXTRAS = setOf("radio", "webradio", "fm", "hd", "hq")
        private fun stationWords(text: String) = words(text).split(' ').filter { it !in EXTRAS }

        private fun words(text: String) = TrackFeatures.normalize(text)
        private fun sameWords(a: String, b: String) = words(a).let { it.isNotEmpty() && it == words(b) }

        /** The song in [raw], or null when there is none: the name of the station (one of [stations]), an advert, an address. */
        fun parse(raw: String, stations: List<String?>): OnAirSong? {
            var text = ENTITIES.entries.fold(raw) { all, (code, sign) -> all.replace(code, sign, ignoreCase = true) }
            FIELDS.matchEntire(text)?.let { m ->
                val title = m.groupValues[2]
                text = if (title.isBlank()) "" else listOf(m.groupValues[1], title).filter { it.isNotBlank() }.joinToString(" - ")
            }
            text = text.replace(BLANKS, " ").replace(REFERENCE, "").trim().take(MAX_LENGTH)
            if (text.none(Char::isLetterOrDigit) || words(text) in NOTHING || ADDRESS.matches(text) || CODES.matches(text)) return null
            val own = stations.filterNotNull().filter { words(it).isNotEmpty() }
            fun isStation(part: String) = own.any { name -> sameWords(name, part) || stationWords(name).let { it.isNotEmpty() && it == stationWords(part) } }
            if (isStation(text)) return null
            // An empty side ("- Title") leaves one part only.
            val parts = " $text ".split(SEPARATOR).map { it.trim() }.filter { part -> part.any(Char::isLetterOrDigit) }
            val said = parts.dropWhile(::isStation).dropLastWhile(::isStation)
            return when {
                said.isEmpty() || words(said.joinToString(" ")) in NOTHING -> null
                said.size == 1 -> OnAirSong(text, said.single())
                else -> OnAirSong(text, said.drop(1).joinToString(" - "), said.first())
            }
        }
    }
}

/** A song heard on [station], and when (epoch ms). */
@Serializable
data class HeardSong(val song: OnAirSong, val station: QueueItem, val heardAt: Long)

/** Songs that the stations announced while they were listened to, newest first, at most [max]. */
class HeardSongs(private val file: File, private val max: Int = 500) {
    private val log = LoggerFactory.getLogger(HeardSongs::class.java)
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(HeardSong.serializer())
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<HeardSong>> = _items

    private fun load(): List<HeardSong> = runCatching {
        AtomicFiles.readOrNull(file)?.let { json.decodeFromString(serializer, it.decodeToString()) }.orEmpty()
    }.getOrElse { log.warn("The songs heard on the radio are unreadable, starting a new list", it); emptyList() }

    /** Adds [song], unless it is the one that this station was already playing (a pause, a connection made again). */
    @Synchronized
    fun add(song: OnAirSong, station: QueueItem, at: Long) {
        val last = _items.value.firstOrNull { it.station.isSameAs(station) }
        if (last != null && last.song.text == song.text && at - last.heardAt < SAME_PLAY_MS) return
        set((listOf(HeardSong(song, station, at)) + _items.value).take(max))
    }

    /** What is known of a song already heard, its cover included. */
    fun known(text: String): OnAirSong? = _items.value.firstOrNull { it.song.text == text && it.song.cover != null }?.song

    /** Completes the entries of [song]. */
    @Synchronized
    fun complete(song: OnAirSong) {
        if (_items.value.any { it.song.text == song.text && it.song != song }) {
            set(_items.value.map { if (it.song.text == song.text) it.copy(song = song) else it })
        }
    }

    @Synchronized
    fun clear() = set(emptyList())

    private fun set(list: List<HeardSong>) {
        _items.value = list
        runCatching { AtomicFiles.write(file, json.encodeToString(serializer, list).encodeToByteArray()) }
            .onFailure { log.warn("Cannot save the songs heard on the radio", it) }
    }

    companion object {
        private const val SAME_PLAY_MS = 15 * 60_000L
        fun QueueItem.isSameAs(other: QueueItem) = extensionId == other.extensionId && track.id == other.track.id
    }
}
