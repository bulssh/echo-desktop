package dev.echodesktop.core.playback.mix

import dev.brahmkshatriya.echo.common.models.Track
import java.text.Normalizer

/** Where a TrackMix candidate came from. [prior] is how much that source is trusted. */
enum class MixSource(val prior: Double) {
    /** The extension's own radio for the seed (closest to a real recommender). */
    Radio(1.0),

    /** "Related" / "more like this" shelves of the seed track. */
    Related(0.85),

    /** Tracks of the seed's artist. */
    Artist(0.65),

    /** Tracks of artists the extension lists as similar. */
    SimilarArtist(0.6),

    /** Files of the local library sharing artists or genres. */
    Local(0.5),

    /** Tracks from the listening history (familiar picks). */
    History(0.4),
}

/** A track TrackMix may play, with the source that proposed it and its rank in that source. */
data class MixCandidate(
    val extensionId: String,
    val track: Track,
    val source: MixSource,
    val rank: Int = 0,
) {
    val features: TrackFeatures by lazy { TrackFeatures.of(track) }
}

/**
 * Normalized metadata used by the scorer. Everything is lowercase and without accents so that
 * the same song found by two extensions (or as a local file) is recognized as one.
 */
class TrackFeatures(
    /** Identity across sources: normalized title + main artist. */
    val key: String,
    val artists: Set<String>,
    val album: String?,
    val genres: Set<String>,
    val year: Int?,
) {
    companion object {
        private val BRACKETS = Regex("""\s*[(\[][^)\]]*[)\]]""")
        private val SUFFIX = Regex("""\s+-\s+.*(remaster|version|live|edit|mix|mono|stereo).*$""", RegexOption.IGNORE_CASE)
        private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
        private val MARKS = Regex("""\p{M}+""")
        private val ARTIST_SPLIT = Regex("""\s*(?:,|;|/|&|\+|\bfeat\.?|\bft\.?|\bfeaturing|\bx\b|\bwith\b)\s*""", RegexOption.IGNORE_CASE)

        fun normalize(text: String): String =
            MARKS.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")
                .replace(NON_WORD, " ").trim()

        fun normalizeTitle(title: String): String = normalize(SUFFIX.replace(BRACKETS.replace(title, ""), "")).ifEmpty { normalize(title) }

        fun artistNames(names: List<String>): Set<String> =
            names.flatMap { it.split(ARTIST_SPLIT) }.map(::normalize).filter { it.isNotEmpty() && it != "unknown artist" }.toSet()

        fun genreTokens(genres: List<String>): Set<String> =
            genres.flatMap { normalize(it).split(' ') }.filter { it.length > 1 }.toSet()

        fun of(track: Track): TrackFeatures {
            val artists = artistNames(track.artists.map { it.name })
            val main = track.artists.firstOrNull()?.name?.let { artistNames(listOf(it)).firstOrNull() }.orEmpty()
            val year = track.releaseDate?.year ?: track.album?.releaseDate?.year
            return TrackFeatures(
                key = normalizeTitle(track.title) + "|" + main,
                artists = artists,
                album = track.album?.title?.let(::normalize)?.takeIf { it.isNotEmpty() && it != "unknown album" }?.let { "$it|$main" },
                genres = genreTokens(track.genres),
                year = year?.takeIf { it in 1000..3000 },
            )
        }
    }
}
