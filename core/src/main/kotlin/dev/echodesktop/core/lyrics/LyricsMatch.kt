package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import java.lang.Character.UnicodeScript
import java.text.Normalizer

/**
 * Tells whether an answer of a lyrics extension is about the track asked for. Some sources search
 * loosely and always answer something: another song of the artist, a song with a close name, a play.
 * Extensions give the title of the song, and usually its artists as the subtitle.
 */
object LyricsMatch {
    enum class Result {
        Same,

        /** The right title, but artists that are not those of the track: often another song of that name. */
        OtherArtist,
        Unrelated,
    }

    /** [source] is the name of the extension: some write it in the subtitle instead of the artists. */
    fun check(track: Track, candidate: Lyrics, source: String): Result {
        val wanted = titles(track.title)
        val given = titles(candidate.title)
        if (wanted.isEmpty() || given.isEmpty()) return Result.Same // Nothing to compare.
        val artist = sameArtist(track, candidate, source)
        if (!shareScript(track.title, candidate.title)) {
            // A translated or romanised title cannot be compared: only the artists can tell.
            return if (artist == false) Result.Unrelated else Result.Same
        }
        return when {
            wanted.none { a -> given.any { b -> alike(a, b) } } -> Result.Unrelated
            artist == false -> Result.OtherArtist
            else -> Result.Same
        }
    }

    /** Whether [candidate] names the artist of [track]: some sources only repeat the title they were asked for. */
    fun namesArtist(track: Track, candidate: Lyrics, source: String): Boolean = sameArtist(track, candidate, source) == true

    /** Null when the artists are unknown on one side, or written in different scripts. */
    private fun sameArtist(track: Track, candidate: Lyrics, source: String): Boolean? {
        val names = track.artists.map { it.name }.filter { words(it).isNotEmpty() }
        val subtitle = candidate.subtitle.orEmpty()
        if (names.isEmpty() || words(subtitle).isEmpty() || holds(words(subtitle), words(source))) return null
        val given = words(subtitle) + words(candidate.title)
        // The uploader of a video is not always the artist, who is then named in its title.
        val found = names.any { holds(given, words(it)) || holds(words(it), words(subtitle)) || shareName(it, subtitle) } ||
            holds(words(track.title), words(subtitle))
        return if (found) true else if (names.none { shareScript(it, subtitle) }) null else false
    }

    /** "The Band" and "Band & Guest" have a full word in common; articles and link words do not count. */
    private fun shareName(a: String, b: String): Boolean {
        val left = words(a).filter { it !in LINK_WORDS }.toSet()
        val right = words(b).filter { it !in LINK_WORDS }.toSet()
        if (left.any { it in right }) return true
        val (x, y) = left.joinToString("") to right.joinToString("")
        return minOf(x.length, y.length) >= MIN_JOINED && (x in y || y in x)
    }

    /** A title as written, and without what is in brackets ("Live", "Remastered", "feat. ..."). */
    private fun titles(title: String): List<List<String>> =
        listOf(words(title), words(title.replace(BRACKETS, " "))).filter { it.isNotEmpty() }.distinct()

    private fun alike(a: List<String>, b: List<String>): Boolean {
        if (holds(a, b) || holds(b, a)) return true
        val (x, y) = a.joinToString("") to b.joinToString("")
        // Spelled with other spaces ("Rock 'n' Roll"), or in a script written without spaces.
        val enough = if (x.any(::isCjk)) MIN_JOINED_CJK else MIN_JOINED
        if (minOf(x.length, y.length) >= enough && (x in y || y in x)) return true
        val common = a.toSet().intersect(b.toSet()).size
        return common * 2 > minOf(a.toSet().size, b.toSet().size)
    }

    /** Whether [part] is found, word for word, in [all]. */
    private fun holds(all: List<String>, part: List<String>): Boolean =
        part.isNotEmpty() && " ${part.joinToString(" ")} " in " ${all.joinToString(" ")} "

    private fun words(text: String): List<String> =
        Normalizer.normalize(text, Normalizer.Form.NFKD).replace(MARKS, "").lowercase()
            .split(SEPARATORS).filter { it.isNotEmpty() }

    private fun shareScript(a: String, b: String): Boolean {
        val left = scripts(a)
        val right = scripts(b)
        return left.isEmpty() || right.isEmpty() || left.any { it in right }
    }

    private fun scripts(text: String): Set<UnicodeScript> = text.codePoints().toArray().filter(Character::isLetter)
        .map { UnicodeScript.of(it) }.map { if (it in CJK) UnicodeScript.HAN else it }.toSet()

    private fun isCjk(c: Char) = UnicodeScript.of(c.code) in CJK

    private const val MIN_JOINED = 5
    private const val MIN_JOINED_CJK = 2
    private val CJK = setOf(UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA)
    private val LINK_WORDS = setOf("the", "and", "of", "a", "feat", "ft", "with", "x", "vs", "le", "la", "les", "et", "de", "los", "el", "y", "der", "die", "das", "und")
    private val BRACKETS = Regex("""\([^)]*\)|\[[^]]*]|（[^）]*）|【[^】]*】""")

    /** Accents, and apostrophes: "don't" is one word. */
    private val MARKS = Regex("""\p{Mn}|['’‘`´]""")
    private val SEPARATORS = Regex("""[^\p{L}\p{N}]+""")
}
