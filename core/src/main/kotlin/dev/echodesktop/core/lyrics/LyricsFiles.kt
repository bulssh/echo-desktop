package dev.echodesktop.core.lyrics

import dev.echodesktop.core.util.withoutByteOrderMark
import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import java.io.File

/** Turns any lyric format into timed lines (-1 times for plain lyrics). */
fun Lyrics.Lyric.toLines(): List<Lyrics.Item> = when (this) {
    is Lyrics.Simple -> text.lines().map { Lyrics.Item(it, -1, -1) }
    is Lyrics.Timed -> list
    is Lyrics.WordByWord -> list.mapNotNull { words ->
        if (words.isEmpty()) null else Lyrics.Item(words.joinToString("") { it.text }, words.first().startTime, words.last().endTime)
    }
}

/** Times of the words of each line of [toLines], when the source gives them. */
fun Lyrics.Lyric.toWords(): List<List<Lyrics.Item>>? = (this as? Lyrics.WordByWord)?.list?.filter { it.isNotEmpty() }

/** Lyrics found for a track, with the name of the extension that gave them. */
data class FoundLyrics(
    val source: String, val lines: List<Lyrics.Item>,
    /** Times of the words, line by line as in [lines]; null when only the lines have one. */
    val words: List<List<Lyrics.Item>>? = null,
    /** The source names the artist of the track: it is not another song with the same title. */
    val sure: Boolean = false,
) {
    val timed: Boolean get() = lines.any { it.startTime >= 0 }

    /** Whether they can be shown: on a [video], whose cut may differ from the song, a text without times is placed too badly by listening. */
    fun isReliable(video: Boolean): Boolean = timed || !video

    /** Without the timings of another version of the song. */
    fun checked(durationMs: Long?): FoundLyrics {
        val kept = LyricsTiming.checked(lines, durationMs)
        return if (kept === lines) this else copy(lines = kept, words = null)
    }
}

/** Timings checked against the audio: lyrics of a longer version of a song run past its end. */
object LyricsTiming {
    /** Rounded durations and trailing credits may put the last line slightly after the end. */
    private const val TOLERANCE_MS = 2_000L

    /** False when a line starts after the end of the track; true for plain lyrics or an unknown duration. */
    fun fits(lines: List<Lyrics.Item>, durationMs: Long?): Boolean {
        if (durationMs == null || durationMs <= 0) return true
        return lines.none { it.text.isNotBlank() && it.startTime > durationMs + TOLERANCE_MS }
    }

    /** The same text without its timings. */
    fun plain(lines: List<Lyrics.Item>): List<Lyrics.Item> = lines.map { Lyrics.Item(it.text, -1, -1) }

    /** [lines], losing their timings when these belong to another version: still readable, never out of time. */
    fun checked(lines: List<Lyrics.Item>, durationMs: Long?): List<Lyrics.Item> =
        if (fits(lines, durationMs)) lines else plain(lines)
}

/** Tells lyrics from other texts: lyrics sites also hold plays, books and articles, found by a loose search. */
object LyricsText {
    /** Nearly twice the densest rap songs (about 22 characters per second over a whole song). */
    private const val MAX_CHARS_PER_SECOND = 40L
    /** Short tracks, and texts with their credits and section names, keep some room. */
    private const val MIN_SECONDS = 180L
    /** Used when the duration is unknown: a long song. */
    private const val DEFAULT_SECONDS = 900L

    /** False when [lines] are far too long to be sung in [durationMs]. */
    fun singable(lines: List<Lyrics.Item>, durationMs: Long?): Boolean {
        val seconds = durationMs?.takeIf { it > 0 }?.let { it / 1000 } ?: DEFAULT_SECONDS
        return lines.sumOf { it.text.trim().length.toLong() } <= seconds.coerceAtLeast(MIN_SECONDS) * MAX_CHARS_PER_SECOND
    }
}

/**
 * Lyrics saved next to audio files as standard `.lrc` files, so downloaded tracks keep their
 * (synced) lyrics offline and other players can read them too.
 */
object LrcFiles {
    /** Bigger files are not lyrics: refuse them instead of loading them in memory. */
    private const val MAX_BYTES = 512 * 1024
    private val TIME = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun sidecar(audio: File): File = File(audio.parentFile, audio.nameWithoutExtension + ".lrc")

    fun format(lines: List<Lyrics.Item>): String = buildString {
        val timed = lines.any { it.startTime >= 0 }
        for (line in lines) {
            val text = line.text.replace('\r', ' ').replace('\n', ' ')
            if (timed && line.startTime >= 0) {
                val ms = line.startTime
                append("[%02d:%02d.%02d]".format(ms / 60_000, (ms / 1000) % 60, (ms % 1000) / 10))
            }
            append(text).append('\n')
        }
    }

    fun parse(content: String): List<Lyrics.Item> {
        val stamped = mutableListOf<Pair<Long, String>>()
        val plain = mutableListOf<String>()
        for (raw in content.lineSequence()) {
            val line = raw.trimEnd('\r')
            val times = TIME.findAll(line).toList()
            // Leading time tags only: "[00:12.30][01:02.00]text" gives the same text at both times.
            var rest = line
            val starts = mutableListOf<Long>()
            for (m in times) {
                if (!rest.startsWith(m.value)) break
                val (min, sec, frac) = m.destructured
                val fraction = frac.padEnd(3, '0').take(3).ifEmpty { "0" }.toLong()
                starts += min.toLong() * 60_000 + sec.toLong() * 1000 + fraction
                rest = rest.removePrefix(m.value)
            }
            when {
                starts.isNotEmpty() -> starts.forEach { stamped += it to rest.trim() }
                Regex("""^\[[a-zA-Z#]+:.*]$""").matches(line.trim()) -> Unit // [ar:...] metadata
                else -> plain += line
            }
        }
        if (stamped.isEmpty()) return plain.dropLastWhile { it.isBlank() }.map { Lyrics.Item(it, -1, -1) }
        val sorted = stamped.sortedBy { it.first }
        return sorted.mapIndexed { i, (start, text) ->
            Lyrics.Item(text, start, sorted.getOrNull(i + 1)?.first ?: (start + 5000))
        }
    }

    /** Lyrics saved next to [audio], or null. Never throws. */
    fun read(audio: File): List<Lyrics.Item>? = load(audio, "")?.lines

    /** The same, with the times of the words when they were saved too, and [source] as their origin. */
    fun load(audio: File, source: String): FoundLyrics? = runCatching {
        val file = sidecar(audio)
        if (!file.isFile || file.length() > MAX_BYTES) return null
        val text = file.readText().withoutByteOrderMark()
        parse(text).takeIf { lines -> lines.any { it.text.isNotBlank() } }?.let { FoundLyrics(source, it, parseWords(text, it)) }
    }.getOrNull()

    /**
     * The times of the words, one tag per line that has some: `[echowords:<line start>|<letters>,<start>,<end>|…]`.
     * Other players skip a tag they do not know, where the usual `<mm:ss.xx>` marks would show up in the text of many.
     */
    fun formatWords(words: List<List<Lyrics.Item>>): String = words.filter { it.isNotEmpty() }.joinToString("") { line ->
        // The spaces before the line are not saved.
        val letters = line.mapIndexed { i, word -> if (i == 0) word.text.trimStart().length else word.text.length }
        line.withIndex().joinToString("|", "[$WORDS${line.first().startTime / 10 * 10}|", "]\n") { (i, word) -> "${letters[i]},${word.startTime},${word.endTime}" }
    }

    /** Words of [lines] from their tags; null when there is none, or when the text has changed since. */
    fun parseWords(content: String, lines: List<Lyrics.Item>): List<List<Lyrics.Item>>? {
        val tags = content.lineSequence().map { it.trim() }.filter { it.startsWith("[$WORDS") && it.endsWith("]") }.mapNotNull { tag ->
            val parts = tag.removePrefix("[$WORDS").removeSuffix("]").split('|')
            val start = parts.first().toLongOrNull() ?: return@mapNotNull null
            start to parts.drop(1).map { w -> w.split(',').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 3 } ?: return@mapNotNull null }
        }.toMap()
        if (tags.isEmpty()) return null
        return lines.map { line ->
            val times = tags[line.startTime] ?: return@map emptyList()
            var at = 0
            val found = times.map { (length, start, end) ->
                val to = (at + length.toInt()).coerceIn(at, line.text.length)
                Lyrics.Item(line.text.substring(at, to), start, end).also { at = to }
            }
            // The spaces at the ends of the line are not saved.
            if (kotlin.math.abs(times.sumOf { it[0] } - line.text.length) <= 2) found else emptyList()
        }.takeIf { all -> all.any { it.isNotEmpty() } }
    }

    private const val WORDS = "echowords:"

    /** Saves [lines] next to [audio]; written to a temporary file first so a crash never leaves half a file. */
    fun write(audio: File, lines: List<Lyrics.Item>, words: List<List<Lyrics.Item>>? = null): File {
        val target = sidecar(audio)
        val tmp = File(target.parentFile, target.name + ".part")
        tmp.writeText(format(lines) + words?.let(::formatWords).orEmpty())
        if (!tmp.renameTo(target)) {
            target.delete()
            check(tmp.renameTo(target)) { "Cannot save ${target.name}" }
        }
        return target
    }
}

/** A service asked for the times of the words when the lyrics extensions only have those of the lines. */
interface WordSource {
    val name: String

    /** Its lyrics with the times of the words. A service that has several for the track gives the first that [suits]. */
    suspend fun find(track: Track, durationMs: Long?, suits: (FoundLyrics) -> Boolean = { true }): FoundLyrics?

    /** Its lyrics for this very title and artist, even with the times of the lines only. */
    suspend fun lines(track: Track, durationMs: Long?): FoundLyrics? = null
}

object LyricsFetcher {
    private val log = org.slf4j.LoggerFactory.getLogger(LyricsFetcher::class.java)

    /** BetterLyrics gives synced lyrics: always ask it first. */
    fun preferred(sources: List<Extension<*>>): List<Extension<*>> =
        sources.sortedBy { if (isBetterLyrics(it)) 0 else 1 }

    fun isBetterLyrics(extension: Extension<*>): Boolean =
        extension.id.contains("betterlyrics", true) || extension.name.replace(" ", "").contains("betterlyrics", true)

    /** Answers of one extension that are looked at: the first is not always the right version. */
    private const val MAX_CANDIDATES = 3

    /**
     * First lyrics found for [track] in [sources] order; with [wantTimed], keeps looking for synced ones.
     * Timings that run past [durationMs] belong to another version of the song: they are passed over,
     * and only their text is kept when nothing better is found.
     */
    suspend fun fetch(
        sources: List<Extension<*>>, extensionId: String, track: Track, wantTimed: Boolean = false,
        durationMs: Long? = track.duration,
    ): FoundLyrics? {
        // Extensions match the version of a song on its duration: give it whenever it is known.
        val query = if ((track.duration ?: 0) <= 0 && durationMs != null && durationMs > 0) track.copy(duration = durationMs) else track
        var fallback: Answer? = null
        for (ext in sources) {
            // The album narrows the search to one release, sometimes the long version: without it the
            // extension can choose among all of them, on the duration. Asked only while nothing fits or nothing is found.
            val queries = if (query.album == null) listOf(query) else listOf(query, query.copy(album = null))
            for (q in queries) {
                val answer = search(ext, extensionId, q, durationMs) ?: continue
                if (answer.fits && (!wantTimed || answer.found.timed)) return answer.found
                // Text meant for this track is better than the text of a longer version.
                if (fallback == null || (answer.fits && !fallback.fits)) fallback = answer
                if (answer.fits) break // Plain lyrics: this extension has no better answer.
            }
        }
        return fallback?.found
    }

    /**
     * What to show instead of [found], if anything: the lyrics of the right song when [found] is those of another one with
     * the same title, then the times of the words when [withWords] is asked for.
     */
    suspend fun improve(
        found: FoundLyrics, sources: List<Extension<*>>, services: List<WordSource>, extensionId: String, track: Track,
        durationMs: Long? = track.duration, withWords: Boolean = true,
    ): FoundLyrics? {
        val asked = HashMap<String, Answer?>()
        val right = corrected(found, sources, services, extensionId, track, durationMs, asked)
        return (if (withWords) withWords(right ?: found, sources, services, extensionId, track, durationMs, asked) else null) ?: right
    }

    /**
     * A source that only repeats the title can give another song that has it. Its text is compared with the one of a
     * source that names the artist. When they differ, synced lyrics with the right words are looked for, then the
     * right words alone are better than the wrong ones in time.
     */
    private suspend fun corrected(
        found: FoundLyrics, sources: List<Extension<*>>, services: List<WordSource>, extensionId: String, track: Track, durationMs: Long?,
        asked: MutableMap<String, Answer?>,
    ): FoundLyrics? {
        if (found.sure) return null
        val others = sources.filter { it.name != found.source }
        val reference = others.firstNotNullOfOrNull { ext -> searchOnce(asked, ext, extensionId, track, durationMs)?.found?.takeIf { it.sure } }
            ?: services.firstNotNullOfOrNull { service -> asking(service) { lines(track, durationMs) }?.checked(durationMs) } ?: return null
        if (LyricsCompare.sameSong(found.lines, reference.lines) != false) return null
        log.info("Lyrics from {} are for another song than those from {}: replaced", found.source, reference.source)
        if (reference.timed) return reference
        fun FoundLyrics?.suits() = this != null && timed && LyricsCompare.sameSong(lines, reference.lines) == true
        for (service in services) asking(service) { lines(track, durationMs) ?: find(track, durationMs) }?.checked(durationMs)?.takeIf { it.suits() }?.let { return it }
        for (ext in others) searchOnce(asked, ext, extensionId, track, durationMs)?.found?.takeIf { it.suits() }?.let { return it }
        return reference
    }

    private suspend fun searchOnce(asked: MutableMap<String, Answer?>, ext: Extension<*>, extensionId: String, track: Track, durationMs: Long?): Answer? {
        if (ext.id !in asked) asked[ext.id] = search(ext, extensionId, track, durationMs)
        return asked[ext.id]
    }

    private suspend fun asking(service: WordSource, question: suspend WordSource.() -> FoundLyrics?): FoundLyrics? = try {
        service.question()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        log.info("Nothing from {}: {}", service.name, e.toString())
        null
    }

    /**
     * Lyrics of [track] with the times of the words, when [found] only has those of the lines or none at all: from the
     * [services], then from the other [sources]. Null when nobody has them, or only for another version of the song.
     * A text without times also takes those of the lines.
     */
    private suspend fun withWords(
        found: FoundLyrics, sources: List<Extension<*>>, services: List<WordSource>, extensionId: String, track: Track,
        durationMs: Long?, asked: MutableMap<String, Answer?>,
    ): FoundLyrics? {
        if (found.words != null) return null
        fun FoundLyrics.fits() = when {
            !timed -> false
            // Without times to compare, only the text tells that it is the same song.
            !found.timed -> LyricsCompare.sameSong(found.lines, lines) == true
            else -> sameVersion(found.lines, lines) && commonLines(found.lines, lines).isNotEmpty()
        }
        fun FoundLyrics?.suits() = this?.words != null && fits()
        var best: FoundLyrics? = null
        for (service in services) {
            val answer = asking(service) { find(track, durationMs) { it.checked(durationMs).suits() } }?.checked(durationMs)?.takeIf { it.suits() } ?: continue
            if (best == null || answer.wordShare() > best.wordShare()) best = answer
            // The next service is only asked when words are missing.
            if (best.wordShare() >= ENOUGH_WORDS) break
        }
        best?.let { log.info("Word times from {}", it.source); return it }
        if (!found.timed) for (service in services) {
            asking(service) { lines(track, durationMs) }?.checked(durationMs)?.takeIf { it.fits() }?.let { log.info("Line times from {}", service.name); return it }
        }
        for (ext in sources) {
            if (ext.name == found.source) continue
            searchOnce(asked, ext, extensionId, track, durationMs)?.takeIf { it.fits }?.found?.takeIf { it.suits() }?.let { return it }
        }
        return null
    }

    /** Share of the lines of several words that have a time for each of them. */
    private fun FoundLyrics.wordShare(): Float {
        val long = lines.indices.filter { lines[it].text.trim().any(Char::isWhitespace) }
        return if (long.isEmpty()) 1f else long.count { (words?.getOrNull(it)?.size ?: 0) > 1 }.toFloat() / long.size
    }

    /** False when the lines that both have are sung at other moments. */
    internal fun sameVersion(a: List<Lyrics.Item>, b: List<Lyrics.Item>): Boolean {
        val gaps = commonLines(a, b)
        return gaps.size < MIN_COMMON_LINES || gaps[gaps.size / 2] <= MAX_GAP_MS
    }

    /** For each line of [a] that [b] has too, how far apart they are sung, from the closest. */
    private fun commonLines(a: List<Lyrics.Item>, b: List<Lyrics.Item>): List<Long> {
        fun key(line: Lyrics.Item) = line.text.lowercase().filter { it.isLetterOrDigit() }
        val times = b.filter { it.startTime >= 0 }.groupBy(::key)
        return a.mapNotNull { line ->
            val key = key(line).takeIf { it.length > 3 } ?: return@mapNotNull null
            times[key]?.minOf { kotlin.math.abs(it.startTime - line.startTime) }
        }.sorted()
    }

    private const val MIN_COMMON_LINES = 3
    private const val ENOUGH_WORDS = 0.9f
    private const val MAX_GAP_MS = 1_500L

    private class Answer(val found: FoundLyrics, val fits: Boolean)

    /** First answer of [ext] that fits the track, or else its first one, without its timings. */
    private suspend fun search(ext: Extension<*>, extensionId: String, track: Track, durationMs: Long?): Answer? {
        val candidates = ext.getIf<LyricsClient, List<Lyrics>> {
            searchTrackLyrics(extensionId, track).pagedDataOfFirst().loadPage(null).data
        }.getOrNull().orEmpty().map { it to LyricsMatch.check(track, it, ext.name) }
            .also { all ->
                val unrelated = all.count { it.second == LyricsMatch.Result.Unrelated }
                if (unrelated > 0) log.info("Lyrics from {}: {} of {} answers are for another song, refused", ext.name, unrelated, all.size)
            }
            .filter { it.second != LyricsMatch.Result.Unrelated }.sortedBy { it.second }.take(MAX_CANDIDATES)
        var other: Answer? = null
        for ((candidate, match) in candidates) {
            val lyrics = ext.getIf<LyricsClient, Lyrics> {
                if (candidate.lyrics == null) loadLyrics(candidate) else candidate
            }.getOrNull()
            val lines = lyrics?.lyrics?.toLines()
            if (lines.isNullOrEmpty()) continue
            if (!LyricsText.singable(lines, durationMs)) {
                log.info("Lyrics from {} ({}): {} lines, too long for a track of {} ms, refused", ext.name, lyrics.subtitle, lines.size, durationMs)
                continue
            }
            // Without timings to compare with the track, the text of another artist is most likely another song.
            val sameArtist = match == LyricsMatch.Result.Same
            if (!sameArtist && lines.none { it.startTime >= 0 }) {
                log.info("Lyrics from {} ({}): same title but another artist, refused", ext.name, lyrics.subtitle)
                continue
            }
            val fits = LyricsTiming.fits(lines, durationMs)
            log.info(
                "Lyrics from {} ({}): {} lines, last at {} ms, track of {} ms, {}", ext.name, lyrics.subtitle, lines.size,
                lines.maxOf { it.startTime }, durationMs, when {
                    !fits -> "made for a longer version"
                    sameArtist -> "accepted"
                    else -> "another artist, kept if nothing better is found"
                },
            )
            val answer = Answer(FoundLyrics(ext.name, lines, lyrics.lyrics?.toWords(), sure = LyricsMatch.namesArtist(track, candidate, ext.name)).checked(durationMs), fits && sameArtist)
            if (answer.fits) return answer
            if (other == null) other = answer
        }
        return other
    }
}
