package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.voice.Phonemes
import java.lang.Character.UnicodeScript
import java.text.Normalizer

/** Tells whether two sources give the text of the same song, whatever their lines, punctuation and small mistakes. */
object LyricsCompare {
    /** Null when it cannot be told: a text too short, or one that may be the other in Latin letters. */
    fun sameSong(a: List<Lyrics.Item>, b: List<Lyrics.Item>): Boolean? {
        val left = a.map { it.text }
        val right = b.map { it.text }
        val x = pairs(left)
        val y = pairs(right)
        if (minOf(x.size, y.size) < MIN_PAIRS) return null
        if (x.count { it in y } >= minOf(x.size, y.size) * SHARED) return true
        val (one, other) = script(left) to script(right)
        // The same words can be written in another script: only a text in a language that is known is not that.
        return if (one == other || (one != LATIN && other != LATIN) || Phonemes.isWrittenIn(if (one == LATIN) left else right)) false else null
    }

    /** Each word with the next one; common words are in every song, seldom in the same order. */
    private fun pairs(lines: List<String>): Set<Pair<String, String>> {
        val text = Normalizer.normalize(lines.filterNot { SECTION.matches(it.trim()) }.joinToString("\n"), Normalizer.Form.NFKD).replace(MARKS, "").lowercase()
        // Written without spaces: each character counts as a word.
        val words = WORD.findAll(text).flatMap { word -> if (word.value.any { script(it) in SPACELESS }) word.value.map { it.toString() } else listOf(word.value) }.toList()
        return words.zipWithNext().toSet()
    }

    private fun script(lines: List<String>): UnicodeScript? =
        lines.asSequence().flatMap { it.asSequence() }.filter { it.isLetter() }.map { script(it).let { s -> if (s in SPACELESS) UnicodeScript.HAN else s } }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    private fun script(letter: Char): UnicodeScript = UnicodeScript.of(letter.code)

    /**
     * Share of the pairs of the shorter text. Among 741 couples of different songs in the same language, none had
     * more than 0.13 in common; a third of the words wrong in the text of the same song still leaves 0.33.
     */
    private const val SHARED = 0.2
    private const val MIN_PAIRS = 25
    private val LATIN = UnicodeScript.LATIN
    private val SPACELESS = setOf(UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA)
    private val SECTION = Regex("""\[[^]]*]""")
    private val MARKS = Regex("""\p{Mn}|['’‘`´]""")
    private val WORD = Regex("""[\p{L}\p{N}]+""")
}
