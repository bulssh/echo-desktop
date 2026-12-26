package dev.echodesktop.core.lyrics.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.WordTimes
import kotlin.math.abs
import kotlin.math.ln

/** What was heard in a song: for each moment, how likely each sound is (natural logarithm), as [Phonemes] numbers them. */
class HeardSounds(val frames: Array<FloatArray>, val frameMs: Double)

/**
 * Places the words of each line on the voice. The words and the start of the lines are known: what is looked
 * for is the best way to go through the sounds of the line, in order, before the next one starts. The likely
 * length of each word ([WordTimes]) decides where the voice is unclear.
 */
object WordAligner {
    /** Words of each of the [lines] with the times heard in [sounds]; a line that could not be placed is left empty. Null when nothing could be. */
    fun align(lines: List<Lyrics.Item>, sounds: HeardSounds): List<List<Lyrics.Item>>? {
        val language = Phonemes.language(lines.map { it.text }) ?: return null
        val likely = WordTimes.complete(lines, null) ?: return null
        fun place(shift: Long, start: Start) = lines.indices.map { i ->
            if (Thread.interrupted()) throw InterruptedException()
            val words = likely[i].map { it.copy(startTime = it.startTime + shift, endTime = it.endTime + shift) }
            if (words.isEmpty()) emptyList() else line(words, WordTimes.span(lines[i], lines.getOrNull(i + 1)), sounds, language, start).orEmpty()
        }
        // Lyrics made for another release are often all early, or all late, by the same time: found first, with
        // more freedom around the start of the lines.
        val gaps = place(0, Start.Unsure).mapIndexedNotNull { i, words -> words.firstOrNull()?.let { it.startTime - lines[i].startTime } }.sorted()
        val shift = if (gaps.size < MIN_LINES) 0 else gaps[gaps.size / 2].takeIf { abs(it) >= MIN_SHIFT_MS } ?: 0
        return place(shift, Start.Known).takeIf { all -> all.any { it.isNotEmpty() } }
    }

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

    /**
     * First frame of each word, then the end of the last one, counted from [from]. `best[w][t]` is the best score
     * with the first w words sung before the frame t; each word is tried from every frame it can start on.
     */
    private fun path(heard: Array<FloatArray>, from: Int, to: Int, words: List<IntArray>, lengths: FloatArray, expected: Int, frameMs: Double, away: Float): IntArray? {
        val size = to - from
        val best = Array(words.size + 1) { FloatArray(size + 1) { NEVER } }
        val origin = Array(words.size + 1) { IntArray(size + 1) }
        for (t in 0 until size) best[0][t] = (-away * abs(t - expected) * frameMs / 1000).toFloat()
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
                for (t in first until end) {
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
                    val odd = if (w == words.lastIndex && length >= lengths[w]) 0f else abs(ln(length / lengths[w])) * ODD_LENGTH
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

    // Chosen on 79 annotated songs in four languages (docs/PAROLES.md).
    private const val LONGEST_MS = 20_000L
    private const val MIN_LINES = 5
    private const val MIN_SHIFT_MS = 100L

    /** Cost of a word that lasts e times more, or less, than is likely. */
    private const val ODD_LENGTH = 2f

    /** Least score of a sound: one badly heard moment must not decide for the whole line. */
    private const val UNHEARD = -12f
    private const val NEVER = -1e9f
}
