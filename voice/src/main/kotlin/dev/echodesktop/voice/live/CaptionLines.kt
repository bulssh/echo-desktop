package dev.echodesktop.voice.live

/** A word of a subtitle and when it is heard, in the time of the player. */
data class CaptionWord(val text: String, val atMs: Long)

/** One line of subtitles. It may still change until [isWhole]. */
data class Caption(val id: Long, val words: List<CaptionWord>, val isWhole: Boolean, val translation: String? = null) {
    val text: String get() = words.joinToString(" ") { it.text }
    val startMs: Long get() = words.first().atMs
}

/** Cuts what is said into lines: at the end of the sentences, at the silences, and before a line gets too long to be read. */
internal class CaptionLines(private var id: Long = 0) {
    /** [endMs] is when its last piece was said. */
    private data class Word(var text: String, val atMs: Double, var endMs: Double, var sure: Float, var pieces: Int) {
        val trust: Float get() = sure / pieces
        /** A word may still be empty: its space is sometimes said to come before its letters. */
        fun endsWith(signs: String) = text.isNotEmpty() && text.last() in signs
    }

    private val current = ArrayList<Word>()

    /**
     * [certain] comes after what was given before, [maybe] after it and may be another one next time. Gives the
     * lines that are over, then the one that goes on. [nowMs] is how far the sound was listened to.
     */
    fun add(certain: List<SpokenPiece>, maybe: List<SpokenPiece>, nowMs: Double): List<Caption> {
        val out = ArrayList<Caption>()
        for (piece in certain) {
            if (isOver(current, piece)) finish(out) else if (isFull(current, piece)) finish(out, bestCut())
            join(current, piece)
        }
        if (maybe.isEmpty() && current.isNotEmpty() && nowMs - current.last().endMs > SILENCE_MS) finish(out)
        // What comes next is not certain yet: it is shown, and forgotten at once. What belongs to the line after waits.
        val shown = current.mapTo(ArrayList()) { it.copy() }
        for (piece in maybe) {
            if (isOver(shown, piece) || isFull(shown, piece)) break
            join(shown, piece)
        }
        // The end of the last word may not have been listened to yet.
        if (shown.size > 1 && nowMs - shown.last().endMs < WORD_MS && shown.last().text.lastOrNull()?.isLetterOrDigit() != false) shown.removeLast()
        caption(shown, false)?.let { out += it }
        return out
    }

    /** Ends the line after its first [count] words; the others begin the next one. */
    private fun finish(out: MutableList<Caption>, count: Int = current.size) {
        val line = current.subList(0, count)
        caption(line, true)?.let { out += it }
        line.clear()
        id++
    }

    /** Where a line that is too long is cut: after a comma, else before a word that often begins a group, in its second half. */
    private fun bestCut(): Int {
        val half = current.size / 2
        return (current.size downTo half + 1).firstOrNull { current[it - 1].endsWith(PAUSES) }
            ?: (current.lastIndex downTo half + 1).firstOrNull { current[it].text.lowercase() in BEGINNINGS }
            ?: current.size
    }

    private fun isOver(words: List<Word>, next: SpokenPiece): Boolean {
        val last = words.lastOrNull() ?: return false
        if (next.atMs - last.endMs > SILENCE_MS) return true
        if (!next.text.startsWith(SPACE)) return false
        return last.endsWith(ENDS) && length(words) >= SHORT || last.endsWith(PAUSES) && length(words) >= LONG
    }

    private fun isFull(words: List<Word>, next: SpokenPiece) = next.text.startsWith(SPACE) && length(words) >= LONGEST

    private fun length(words: List<Word>) = words.sumOf { it.text.length + 1 }

    private fun join(words: MutableList<Word>, piece: SpokenPiece) {
        val last = words.lastOrNull()
        val text = piece.text.removePrefix("$SPACE")
        if (last == null || piece.text.startsWith(SPACE)) words += Word(text, piece.atMs, piece.atMs, piece.sure, 1)
        else { last.text += text; last.sure += piece.sure; last.pieces++; last.endMs = piece.atMs }
    }

    /** Null for what is most likely not speech: songs and noises give a few unlikely words. */
    private fun caption(words: List<Word>, whole: Boolean): Caption? {
        val shown = words.filter { it.text.isNotEmpty() }
        if (shown.isEmpty() || shown.sumOf { it.trust.toDouble() } / shown.size < UNSURE) return null
        return Caption(id, shown.map { CaptionWord(it.text, it.atMs.toLong()) }, whole)
    }

    private companion object {
        const val SPACE = '▁'
        const val ENDS = ".?!…"
        const val PAUSES = ",;:"
        const val SHORT = 20
        const val LONG = 80
        const val LONGEST = 150
        const val SILENCE_MS = 1_500.0
        const val WORD_MS = 250.0
        const val UNSURE = 0.45

        /** In French, English, German and Spanish. */
        val BEGINNINGS = (
            "et ou mais donc car que qui quand comme si pour parce avec dans sur où alors puis " +
                "and or but so because that which who when if for with in on where then " +
                "und oder aber denn dass weil wenn der die das für mit wo dann " +
                "y o pero porque que quien cuando si para con en donde entonces"
            ).split(' ').toSet()
    }
}
