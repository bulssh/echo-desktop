package dev.echodesktop.core.lyrics.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.WordTimes
import kotlin.math.abs
import kotlin.math.ln

/** What was heard in a song: for each moment, how likely each sound is (natural logarithm), as [Phonemes] numbers them. */
class HeardSounds(val frames: List<FloatArray>, val frameMs: Double)

/**
 * Places the words of each line on the voice. The words and the start of the lines are known: what is looked
 * for is the best way to go through the sounds of the line, in order, before the next one starts. The likely
 * length of each word ([WordTimes]) decides where the voice is unclear.
 */
class WordAligner(private val lines: List<Lyrics.Item>, language: SungLanguage) {
    private val languages = lines.map { Phonemes.languageOf(it.text, language) }
    private val likely = WordTimes.complete(lines, null) ?: lines.map { emptyList() }
    private val gaps = arrayOfNulls<Long>(lines.size)
    private val looked = BooleanArray(lines.size)
    private val placed = arrayOfNulls<List<Lyrics.Item>>(lines.size)
    private var shift = 0L

    /**
     * Words of each line with the times heard in [sounds]. A line that is not over yet is left empty, unless the song has
     * [ended], and so is one that could not be placed. To be called again as the song goes on.
     */
    fun words(sounds: HeardSounds, ended: Boolean): List<List<Lyrics.Item>> {
        fun place(i: Int, by: Long, start: Start) =
            line(likely[i].map { it.copy(startTime = it.startTime + by, endTime = it.endTime + by) }, span(i), sounds, languages[i], start).orEmpty()
        val heardMs = sounds.frames.size * sounds.frameMs
        val ready = lines.indices.filter { likely[it].isNotEmpty() && (ended || lines[it].startTime + span(it).coerceAtMost(LONGEST_MS) + abs(shift) + Start.Unsure.lateMs <= heardMs) }
        // Lyrics made for another release are often all early, or all late, by the same time: found first, with
        // more freedom around the start of the lines.
        for (i in ready) if (!looked[i]) {
            looked[i] = true
            gaps[i] = place(i, 0, Start.Unsure).firstOrNull()?.let { it.startTime - lines[i].startTime }
        }
        val known = gaps.filterNotNull().sorted()
        val now = if (known.size < MIN_LINES) 0 else known[known.size / 2].takeIf { abs(it) >= MIN_SHIFT_MS } ?: 0
        if (now != shift && (ended || abs(now - shift) >= MIN_CHANGE_MS)) { shift = now; placed.fill(null) }
        for (i in ready) if (placed[i] == null) placed[i] = place(i, shift, Start.Known)
        return placed.map { it.orEmpty() }
    }

    private fun span(i: Int) = WordTimes.span(lines[i], lines.getOrNull(i + 1))

    companion object {
        /** Words of [lines] in a whole song, or null when none could be placed. */
        fun align(lines: List<Lyrics.Item>, sounds: HeardSounds): List<List<Lyrics.Item>>? =
            Phonemes.language(lines.map { it.text })?.let { WordAligner(lines, it).words(sounds, ended = true) }?.takeIf { all -> all.any { it.isNotEmpty() } }

        // Chosen on 79 annotated songs in four languages (docs/PAROLES.md).
        private const val LONGEST_MS = 60_000L
        private const val MIN_LINES = 5
        private const val MIN_SHIFT_MS = 100L

        /** A smaller change in the middle of the song is not worth moving all the words. */
        private const val MIN_CHANGE_MS = 60L

        /** Cost of a word that lasts e times more, or less, than is likely. */
        private const val ODD_LENGTH = 2f

        /** A word more than [SLOW] times longer than is likely has a break in it: one more cost, but for the last one, which may be held. */
        private const val SLOW = 2f
        private const val TOO_SLOW = 5f
        private const val LONGEST_WORD_MS = 12_000

        /** Cost of each second before the first word, on top of the voices heard meanwhile; none of these counts more than [OTHER_VOICE]. */
        private const val WAITING = 0.5f
        private const val OTHER_VOICE = -3f

        /** Least score of a sound: one badly heard moment must not decide for the whole line. */
        private const val UNHEARD = -12f
        private const val NEVER = -1e9f

        /** Words of one line whose start is known, from their [likely] times; empty when they could not be placed. */
        internal fun known(likely: List<Lyrics.Item>, spanMs: Long, sounds: HeardSounds, language: SungLanguage): List<Lyrics.Item> =
            if (likely.isEmpty()) emptyList() else line(likely, spanMs, sounds, language, Start.Known).orEmpty()

        /** How far from its time a line may start, and what it costs to start one second away from it. */
        private enum class Start(val earlyMs: Double, val lateMs: Double, val away: Float) { Unsure(1_200.0, 600.0, 3f), Known(400.0, 100.0, 20f) }

        private fun line(words: List<Lyrics.Item>, spanMs: Long, sounds: HeardSounds, language: SungLanguage, about: Start): List<Lyrics.Item>? {
            val frameMs = sounds.frameMs
            val start = words.first().startTime
            val from = ((start - about.earlyMs) / frameMs).toInt().coerceAtLeast(0)
            val to = (((start + spanMs.coerceAtMost(LONGEST_MS)) + about.lateMs) / frameMs).toInt().coerceAtMost(sounds.frames.size)
            // Signs alone go with the word before them.
            val spoken = words.map { Phonemes.of(it.text, language) }
            val sung = words.indices.filter { spoken[it].isNotEmpty() }
            if (sung.isEmpty() || to - from < sung.sumOf { spoken[it].size } + 2) return null
            val lengths = FloatArray(sung.size) { ((words[sung[it]].endTime - words[sung[it]].startTime) / frameMs).toFloat().coerceAtLeast(1f) }
            val bounds = path(sounds.frames, from, to, sung.map { spoken[it] }, lengths, (start / frameMs).toInt() - from, frameMs, about.away) ?: return null
            val out = arrayOfNulls<Lyrics.Item>(words.size)
            sung.forEachIndexed { n, i -> out[i] = words[i].copy(startTime = ((from + bounds[n]) * frameMs).toLong(), endTime = ((from + bounds[n + 1]) * frameMs).toLong()) }
            var last = start
            return words.mapIndexed { i, word -> (out[i] ?: word.copy(startTime = last, endTime = last + 1)).also { last = it.endTime } }
        }

        private fun oddness(ratio: Float) = abs(ln(ratio)) * ODD_LENGTH + if (ratio > SLOW) ln(ratio / SLOW) * TOO_SLOW else 0f

        /**
         * First frame of each word, then the end of the last one, counted from [from]. `best[w][t]` is the best score
         * with the first w words sung before the frame t; each word is tried from every frame it can start on.
         */
        private fun path(heard: List<FloatArray>, from: Int, to: Int, words: List<IntArray>, lengths: FloatArray, expected: Int, frameMs: Double, away: Float): IntArray? {
            val size = to - from
            val best = Array(words.size + 1) { FloatArray(size + 1) { NEVER } }
            val origin = Array(words.size + 1) { IntArray(size + 1) }
            var voices = 0f
            for (t in 0 until size) {
                val off = (abs(t - expected) * frameMs / 1000).toFloat()
                // Many lines are given as soon as the one before is over: when nobody sings yet, the first word waits.
                best[0][t] = if (t <= expected) -away * off else maxOf(-away * off, voices - WAITING * off)
                if (t >= expected) voices += maxOf(heard[from + t][Phonemes.SILENCE], OTHER_VOICE)
            }
            val longestWord = (LONGEST_WORD_MS / frameMs).toInt()
            fun score(t: Int, sound: Int) = maxOf(heard[from + t][sound], UNHEARD)
            for ((w, word) in words.withIndex()) {
                // A sound, then the silence that may follow it, and so on.
                val states = FloatArray(2 * word.size)
                // Sounds left to sing after this word: no use going further.
                val end = size - (w + 1 until words.size).sumOf { words[it].size }
                for (first in 0 until end) {
                    val before = best[w][first]
                    if (before <= NEVER / 2) continue
                    states.fill(NEVER)
                    for (t in first until minOf(end, first + longestWord)) {
                        val silence = score(t, Phonemes.SILENCE)
                        for (s in states.indices.reversed()) {
                            var value = states[s]
                            if (s > 0 && states[s - 1] > value) value = states[s - 1]
                            if (s > 1 && s % 2 == 0 && states[s - 2] > value) value = states[s - 2]
                            if (t == first) value = if (s == 0) 0f else NEVER
                            states[s] = if (value > NEVER / 2) value + (if (s % 2 == 0) score(t, word[s / 2]) else silence) else NEVER
                        }
                        val done = maxOf(states[states.size - 1], states[states.size - 2])
                        if (done <= NEVER / 2) continue
                        val length = t + 1 - first
                        // The last word may be held as long as the singer likes.
                        val odd = if (w == words.lastIndex && length >= lengths[w]) 0f else oddness(length / lengths[w])
                        val total = before + done - odd
                        if (total > best[w + 1][t + 1]) { best[w + 1][t + 1] = total; origin[w + 1][t + 1] = first }
                    }
                }
            }
            var after = 0f
            var top = NEVER
            var end = -1
            for (t in size downTo 1) {
                if (t < size) after += score(t, Phonemes.SILENCE)
                val total = best[words.size][t] + after
                if (best[words.size][t] > NEVER / 2 && total > top) { top = total; end = t }
            }
            if (end < 0) return null
            return IntArray(words.size + 1).also { bounds ->
                bounds[words.size] = end
                for (w in words.size downTo 1) bounds[w - 1] = origin[w][bounds[w]]
            }
        }
    }
}
