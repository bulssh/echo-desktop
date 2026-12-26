package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics

/**
 * Parts of a song where nobody sings. A line has no reliable end in most lyrics: it would stay lit until the next
 * one, however long the music plays in between. A [NOTE] line takes over once the voice is silent.
 */
object LyricBreaks {
    const val NOTE = "♪"

    /** [lines] with a line for each long silence of the voice, and the times of their words. */
    class Song(val lines: List<Lyrics.Item>, val words: List<List<Lyrics.Item>>?)

    fun isBreak(line: Lyrics.Item): Boolean = line.startTime >= 0 && SILENCE.matches(line.text)

    /** [words] are the times that a source gives, or that were heard; the others are estimated. */
    fun mark(lines: List<Lyrics.Item>, words: List<List<Lyrics.Item>>?, durationMs: Long?): Song {
        val times = WordTimes.complete(lines, words) ?: return Song(lines, null)
        val shown = mutableListOf<Lyrics.Item>()
        val shownWords = mutableListOf<List<Lyrics.Item>>()
        var silentFrom = 0L
        // Said by the source itself, with an empty line.
        var marked: Long? = null
        // A line without a time may be sung in between: nothing is known of this silence.
        var unsure = false
        fun rest(until: Long) {
            val from = marked ?: silentFrom
            if (!unsure && until - from >= SHORTEST_MS) { shown += Lyrics.Item(NOTE, from, until); shownWords += emptyList<Lyrics.Item>() }
            marked = null
            unsure = false
        }
        lines.forEachIndexed { i, given ->
            val line = given.copy(startTime = voiceStart(given, lines.getOrNull(i + 1), words?.getOrNull(i).orEmpty()))
            if (isBreak(line)) {
                marked = marked ?: line.startTime
                return@forEachIndexed
            }
            if (line.startTime >= 0) {
                rest(line.startTime)
                // Two voices can overlap: the one that ends last counts.
                silentFrom = maxOf(silentFrom, voiceEnd(line, lines.getOrNull(i + 1), words?.getOrNull(i).orEmpty(), times[i]))
            } else if (line.text.isNotBlank()) unsure = true
            shown += line
            shownWords += times[i]
        }
        if (durationMs != null && durationMs > 0) rest(durationMs)
        return Song(shown, shownWords)
    }

    /** Many lines are given as soon as the one before is over, long before they are sung. */
    private fun voiceStart(line: Lyrics.Item, next: Lyrics.Item?, known: List<Lyrics.Item>): Long {
        val sung = known.firstOrNull()?.startTime ?: return line.startTime
        if (line.startTime < 0 || sung - line.startTime < EARLY_MS || (next != null && next.startTime in 0..sung)) return line.startTime
        return sung
    }

    private fun voiceEnd(line: Lyrics.Item, next: Lyrics.Item?, known: List<Lyrics.Item>, estimated: List<Lyrics.Item>): Long {
        if (known.isNotEmpty()) return known.maxOf { it.endTime } + KNOWN_REST_MS
        // Most sources repeat the start of the next line as the end of this one: that says nothing.
        if (next != null && line.endTime in line.startTime + 1 until next.startTime) return line.endTime + KNOWN_REST_MS
        return (estimated.lastOrNull()?.endTime ?: line.startTime) + ESTIMATED_REST_MS
    }

    /** A breath between two lines is not a break. */
    private const val SHORTEST_MS = 4_000L
    private const val KNOWN_REST_MS = 400L

    /** A line given this long before its first word waits for it. */
    private const val EARLY_MS = 700L
    /** The last word may be held far longer than its syllables let guess. */
    private const val ESTIMATED_REST_MS = 1_500L
    private val SILENCE = Regex("""[\s♩♪♫♬🎵🎶…]*|[\[(]\s*(instrumental|music|musique)\s*[])]""", RegexOption.IGNORE_CASE)
}
