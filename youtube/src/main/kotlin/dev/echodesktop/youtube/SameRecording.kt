package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.models.Track
import java.text.Normalizer
import kotlin.math.abs

/** Tells whether two services name the same recording. In doubt it is no: a wrong song is worse than none. */
internal object SameRecording {
    private const val MAX_GAP_MS = 4_000L

    /** Words that make another recording of a song when only one of the two titles has them. */
    private val VERSIONS = setOf(
        "live", "remix", "mix", "edit", "acoustic", "acoustique", "unplugged", "instrumental", "karaoke", "cover", "demo", "session", "sessions",
        "orchestral", "symphonic", "piano", "stripped", "reprise", "sped", "slowed", "reverb", "nightcore", "8d", "extended", "dub", "vip", "bootleg", "tribute",
        "rework", "version", "cappella", "acapella",
    )

    /** Said of the same recording: another pressing, or the name of the version everybody knows. */
    private val NEUTRAL = Regex("""\b((\d{4}\s+)?(digital(ly)?\s+)?remaster(ed)?(\s+\d{4})?(\s+version)?|(album|original|single|radio|explicit|clean)\s+version|original\s+mix|mono|stereo|deluxe|bonus\s+track|official\s+(music\s+)?(video|audio)|lyrics?(\s+video)?)\b""")
    private val GUESTS = Regex("""\s*[(\[]?\b(feat|ft|featuring|avec|with)\b\.?\s[^)\]]*[)\]]?""")
    private val MARKS = Regex("""\p{Mn}|['’‘`´]""")
    private val SEPARATORS = Regex("""[^\p{L}\p{N}]+""")

    fun check(wanted: Track, found: Track): Boolean {
        val (a, b) = title(wanted.title) to title(found.title)
        if (a.isEmpty() || a.filter { it in VERSIONS }.toSet() != b.filter { it in VERSIONS }.toSet()) return false
        // Spelled with other spaces: "Rock 'n' Roll".
        if (a.joinToString("") != b.joinToString("")) return false
        if (!sameArtist(wanted, found)) return false
        val lengths = (wanted.duration ?: return false) to (found.duration ?: return false)
        return abs(lengths.first - lengths.second) <= MAX_GAP_MS
    }

    private fun sameArtist(wanted: Track, found: Track): Boolean {
        // One service joins the names that the other lists.
        val given = found.artists.map { words(it.name).joinToString(" ", " ", " ") }
        return wanted.artists.map { words(it.name).joinToString(" ", " ", " ") }.any { name -> name.isNotBlank() && given.any { it.isNotBlank() && (name in it || it in name) } }
    }

    private fun title(text: String): List<String> = words(plain(text).replace(NEUTRAL, " ").replace(GUESTS, " "))
    private fun words(text: String): List<String> = plain(text).split(SEPARATORS).filter { it.isNotEmpty() }
    private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(MARKS, "").lowercase()
}
