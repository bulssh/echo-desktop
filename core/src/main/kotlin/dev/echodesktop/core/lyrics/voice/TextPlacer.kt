package dev.echodesktop.core.lyrics.voice

/**
 * Finds when each line of a text without any time is sung, from the sounds of the song heard so far. The best way
 * through the whole text is kept up to date as sounds are added: a line can be left out by the singer, and voices
 * that are not in the text (choirs, repeated parts) can come between two lines.
 */
class TextPlacer(lines: List<String>, language: SungLanguage) {
    /** When a line is sung, in frames, and how well its sounds were heard: 0 is as well as can be. */
    class Placed(val line: Int, val from: Int, val to: Int, val fit: Float, val sounds: Int)

    /** Sound of each state; [REST] between the lines. */
    private val sound: IntArray
    private val lineOf: IntArray
    /** State of the rest that comes before each line, then after the last one. */
    private val rests: IntArray
    private var best: FloatArray
    /** How each state was reached at each frame: four of them in a byte, since a long song has millions. */
    private val moves = ArrayList<ByteArray>()
    /** Score of the best sound at each frame, whatever the text says. */
    private val top = ArrayList<Float>()
    private val scores = ArrayList<FloatArray>()

    init {
        val sounds = mutableListOf(REST)
        val owner = mutableListOf(-1)
        val starts = mutableListOf(0)
        lines.forEachIndexed { i, text ->
            val sung = Phonemes.languageOf(text, language)
            val spoken = text.split(' ', '\t').map { Phonemes.of(it, sung) }.filter { it.isNotEmpty() }
            for (word in spoken) for (phone in word) { sounds += phone; owner += i; sounds += Phonemes.SILENCE; owner += i }
            // The silence after the last sound is the rest itself.
            if (spoken.isNotEmpty()) { sounds[sounds.lastIndex] = REST; owner[owner.lastIndex] = -1; starts += sounds.lastIndex }
        }
        sound = sounds.toIntArray(); lineOf = owner.toIntArray(); rests = starts.toIntArray()
        best = FloatArray(sound.size) { NEVER }
    }

    private val phones = lineOf.indices.filter { sound[it] >= 0 && sound[it] != Phonemes.SILENCE }.groupingBy { lineOf[it] }.eachCount()

    private val sizes = IntArray(rests.size - 1) { r -> phones.getValue(lineOf[rests[r] + 1]) }

    /** Number of sounds in the whole text. */
    val sounds: Int get() = sizes.sum()

    /** Sounds of the text up to each state. */
    private val before = IntArray(sound.size).also { for (s in 1 until it.size) it[s] = it[s - 1] + if (sound[s] >= 0 && sound[s] != Phonemes.SILENCE) 1 else 0 }

    /** How well the song heard so far goes with the text, wherever it has got to in it. */
    val score: Float get() = reached(furthest())

    private fun reached(s: Int) = best[s] + EXPECTED * before[s]

    /** Where the singer is likely to be. Saying nothing costs little, so each sound of the text that is passed counts in its favour. */
    private fun furthest() = best.indices.maxBy { reached(it) }

    fun add(frames: List<FloatArray>) {
        for (frame in frames) {
            val rest = maxOf(frame[Phonemes.SILENCE], UNKNOWN_VOICE)
            fun score(s: Int) = if (sound[s] == REST) rest else maxOf(frame[sound[s]], UNHEARD) - (if (sound[s] == Phonemes.SILENCE) HOLD else 0f)
            val move = ByteArray((sound.size + 3) / 4)
            val next = FloatArray(sound.size)
            if (moves.isEmpty()) { next.fill(NEVER); next[0] = rest; if (next.size > 1) next[1] = score(1) } else {
                for (s in sound.indices) {
                    var value = best[s]
                    var from = STAY
                    if (s > 0 && best[s - 1] > value) { value = best[s - 1]; from = NEXT }
                    // From a sound to the next one without a silence.
                    if (s > 1 && sound[s] != REST && sound[s] != Phonemes.SILENCE && lineOf[s - 2] == lineOf[s] && best[s - 2] > value) { value = best[s - 2]; from = SKIP }
                    next[s] = value + score(s); move.put(s, from)
                }
                for (r in 1 until rests.size) {
                    val value = next[rests[r - 1]] - LEFT_OUT - LEFT_SOUND * sizes[r - 1]
                    if (value > next[rests[r]]) { next[rests[r]] = value; move.put(rests[r], LEAP) }
                }
            }
            best = next
            moves += move
            top += frame.max()
            scores += frame
        }
    }

    private fun ByteArray.at(s: Int) = (this[s shr 2].toInt() shr (2 * (s and 3))) and 3

    /** Each one is written once, then at most replaced by a [LEAP], which has all the bits. */
    private fun ByteArray.put(s: Int, move: Int) { this[s shr 2] = (this[s shr 2].toInt() or (move shl (2 * (s and 3)))).toByte() }

    /** The lines sung so far. Without [ended], the last seconds are left out: what comes next may change them. */
    fun placed(ended: Boolean): List<Placed> {
        if (moves.isEmpty()) return emptyList()
        var s = if (ended) rests.last() else furthest()
        val out = ArrayList<Placed>()
        var to = -1
        var lost = 0f
        var line = -1
        for (t in moves.indices.reversed()) {
            if (lineOf[s] >= 0) {
                if (lineOf[s] != line) { line = lineOf[s]; to = t + 1; lost = 0f }
                lost += top[t] - maxOf(scores[t][sound[s]], UNHEARD)
            }
            var before = s
            // Lines left out are crossed within one frame.
            while (moves[t].at(before) == LEAP) before = rests[rests.binarySearch(before) - 1]
            before -= moves[t].at(before)
            if (t == 0) before = -1
            val owner = if (before >= 0) lineOf[before] else -1
            if (line >= 0 && owner != line) {
                if (ended || to < moves.size - SETTLED) out += Placed(line, t, to, lost / phones.getValue(line), phones.getValue(line))
                line = -1
            }
            if (before < 0) break
            s = before
        }
        return out.asReversed()
    }

    private companion object {
        const val REST = -1
        const val STAY = 0
        const val NEXT = 1
        const val SKIP = 2
        const val LEAP = 3
        const val NEVER = -1e9f

        // Chosen on 79 annotated songs in four languages, whole, with lines missing and with lines too many (docs/PAROLES.md).
        const val UNHEARD = -12f

        /** Least score of a moment between two lines: someone may sing what is not in the text. */
        const val UNKNOWN_VOICE = -1.2f

        /** Cost of a silence inside a line, for each frame: a long one is rather between two lines. */
        const val HOLD = 0.2f

        /** Cost of a line that is not sung, and what each of its sounds adds. */
        const val LEFT_OUT = 30f
        const val LEFT_SOUND = 4f

        /** Worth of a sound of the text that was gone through. */
        const val EXPECTED = 4f

        /** The last 8 s are not sure yet. */
        const val SETTLED = 230
    }
}
