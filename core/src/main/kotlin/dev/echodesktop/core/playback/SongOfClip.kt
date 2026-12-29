package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import java.text.Normalizer
import kotlin.math.abs

/**
 * YouTube Music often gives the video of a song, whose introduction, scenes and cuts are not in the lyrics: these are
 * timed on the song of the album. Finds that one among the results of a search, and nothing in case of doubt.
 */
object SongOfClip {
    /** Only the cover, a still picture of the video, and the missing album tell a video from a song there. */
    fun isClip(track: Track): Boolean =
        track.album == null && (track.cover as? ImageHolder.NetworkRequestImageHolder)?.request?.url?.startsWith(VIDEO_STILLS) == true

    fun query(clip: Track): String = (listOf(title(clip)) + listOfNotNull(clip.artists.firstOrNull()?.name)).joinToString(" ")

    fun choose(clip: Track, results: List<Track>): Track? {
        val wanted = words(title(clip))
        if (wanted.isEmpty()) return null
        return results.firstOrNull { song ->
            song.id != clip.id && !isClip(song) && song.album != null && song.isPlayable == Track.Playable.Yes &&
                words(title(song)) == wanted && kind(song) == kind(clip) && sharesArtist(clip, song) && nearInLength(clip, song)
        }
    }

    private fun nearInLength(clip: Track, song: Track): Boolean {
        val a = clip.duration?.takeIf { it > 0 } ?: return true
        val b = song.duration?.takeIf { it > 0 } ?: return true
        return abs(a - b) <= MAX_DIFFERENCE_MS
    }

    private fun sharesArtist(clip: Track, song: Track): Boolean {
        val named = clip.artists.map { words(it.name) }.filter { it.isNotEmpty() }
        // The account of an artist is sometimes "ArtistVEVO"; the title of the video may be "Artist - Song".
        val joined = named.map { it.joinToString("").removeSuffix("vevo") }
        val before = clip.title.substringBefore(" - ", "").let(::words).joinToString("")
        return song.artists.any { artist -> words(artist.name).joinToString("").let { it.isNotEmpty() && (it in joined || it == before) } }
    }

    /** The name of the song alone: no artist before it, nothing in brackets after it. */
    private fun title(track: Track): String = withoutArtist(track).replace(BRACKETS, " ").replace(GUESTS, " ").trim()

    private fun withoutArtist(track: Track): String {
        val before = words(track.title.substringBefore(" - ", "")).joinToString("")
        val artist = before.isNotEmpty() && track.artists.any { words(it.name).joinToString("").removeSuffix("vevo") == before }
        return if (artist) track.title.substringAfter(" - ") else track.title
    }

    /** What makes another recording of the same song: a live one is not replaced by the one of the studio. */
    private fun kind(track: Track): Set<String> = words(withoutArtist(track)).filterTo(HashSet()) { it in KINDS }

    private fun words(text: String): List<String> = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(MARKS, "").lowercase().split(SEPARATORS).filter { it.isNotEmpty() }

    private const val VIDEO_STILLS = "https://i.ytimg.com/vi"
    private const val MAX_DIFFERENCE_MS = 120_000L
    private val KINDS = setOf(
        "live", "remix", "mix", "acoustic", "acoustique", "karaoke", "cover", "reprise", "instrumental", "slowed", "sped", "nightcore", "demo",
        "orchestral", "piano", "extended", "edit", "session", "sessions", "concert", "unplugged", "mashup", "8d", "reverb",
    )
    private val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*\]""")
    private val GUESTS = Regex("""\s(feat\.?|ft\.?)\s.*""", RegexOption.IGNORE_CASE)
    private val MARKS = Regex("""\p{Mn}|['’‘`´]""")
    private val SEPARATORS = Regex("""[^\p{L}\p{N}]+""")
}
