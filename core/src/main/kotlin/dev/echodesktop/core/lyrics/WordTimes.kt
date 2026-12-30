package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics
import java.lang.Character.UnicodeScript
import java.text.Normalizer

/**
 * Likely times of the words of a line that only has a start and an end. The words share the time that
 * the voice takes, by their number of syllables; how fast this song is sung comes from its other lines,
 * so that a line before a long instrumental part does not drag on until the next one.
 */
object WordTimes {
    /** The words of each of the [lines]: those of the source where [known] has them, estimated elsewhere. Null when nothing has a time. */
    fun complete(lines: List<Lyrics.Item>, known: List<List<Lyrics.Item>>?): List<List<Lyrics.Item>>? {
        if (lines.none { it.startTime >= 0 }) return null
        val chunks = lines.map { if (it.startTime >= 0) split(it.text) else emptyList() }
        val spans = lines.mapIndexed { i, line -> span(line, lines.getOrNull(i + 1)) }
        val pace = pace(chunks, spans)
        return lines.mapIndexed { i, line ->
            // A line given in one piece would light up at once.
            known?.getOrNull(i)?.takeIf { it.size > 1 || (it.size == 1 && chunks[i].size <= 1) } ?: estimate(chunks[i], line.startTime, spans[i], pace)
        }
    }

    /** How many words [text] has, or characters in the scripts written without spaces. */
    internal fun count(text: String): Int = split(text).size

    private class Chunk(val text: String, val weight: Float, val pause: Float)

    /** Time between a line and the next one, or its own end when it comes before. */
    internal fun span(line: Lyrics.Item, next: Lyrics.Item?): Long {
        val ends = listOfNotNull(next?.startTime, line.endTime).filter { it > line.startTime }
        return (ends.minOrNull() ?: (line.startTime + UNKNOWN_SPAN_MS)) - line.startTime
    }

    /** Milliseconds per syllable: a rather fast line of the song, since slower ones include silences. */
    private fun pace(chunks: List<List<Chunk>>, spans: List<Long>): Float {
        val all = chunks.indices.filter { chunks[it].size > 1 }.map { spans[it] / total(chunks[it]) }.sorted()
        return (all.getOrNull((all.size * 0.35f).toInt()) ?: USUAL_PACE_MS).coerceIn(MIN_PACE_MS, MAX_PACE_MS)
    }

    private fun total(chunks: List<Chunk>) = chunks.sumOf { (it.weight + it.pause).toDouble() }.toFloat().coerceAtLeast(1f)

    private fun estimate(chunks: List<Chunk>, start: Long, span: Long, pace: Float): List<Lyrics.Item> {
        if (chunks.isEmpty()) return emptyList()
        val total = total(chunks)
        // A slower line than the others is sung slower too, up to a point.
        val unit = minOf(span * 0.96f, total * pace * SLOWER) / total
        var at = start.toFloat()
        return chunks.map { chunk ->
            val from = at
            val to = from + chunk.weight * unit
            at = to + chunk.pause * unit
            Lyrics.Item(chunk.text, from.toLong(), to.toLong().coerceAtLeast(from.toLong() + 1))
        }
    }

    /** Words with the space that follows them; each character of the scripts written without spaces. */
    private fun split(text: String): List<Chunk> {
        val parts = mutableListOf<String>()
        for (word in WORD.findAll(text).map { it.value }) {
            var from = 0
            for (i in 1 until word.length) {
                // Marks, small kana and punctuation stay with the character before them.
                if ((word[i].isSpaceless() || word[i - 1].isSpaceless()) && word[i].isLetterOrDigit() && word[i] !in SMALL_KANA) {
                    parts += word.substring(from, i); from = i
                }
            }
            parts += word.substring(from)
        }
        if (parts.none { part -> part.any { it.isLetterOrDigit() } }) return emptyList()
        return parts.mapIndexed { i, part ->
            val held = if (i == parts.lastIndex) HELD_AT_END else 0f
            Chunk(part, weight(part) + held, if (part.trimEnd().lastOrNull()?.let { it in PAUSES } == true) PAUSE else 0f)
        }
    }

    private fun weight(word: String): Float {
        val letters = word.count { it.isLetterOrDigit() }
        if (letters == 0) return 0.1f
        return 0.3f + 0.55f * syllables(word, letters) + 0.04f * letters
    }

    private fun syllables(word: String, letters: Int): Float {
        val plain = Normalizer.normalize(word, Normalizer.Form.NFKD).lowercase().filter { it.isLetter() }
        val script = plain.firstOrNull()?.let { UnicodeScript.of(it.code) }
        if (word.first().isSpaceless() || script == null) return letters.toFloat()
        val hangul = word.count { UnicodeScript.of(it.code) == UnicodeScript.HANGUL }
        if (hangul > 0) return hangul.toFloat()
        val vowels = VOWELS[script] ?: return (letters / 2.4f).coerceAtLeast(1f)
        var groups = 0
        plain.forEachIndexed { i, c -> if (c in vowels && plain.getOrNull(i - 1)?.let { it in vowels } != true) groups++ }
        // The e at the end of "love" or "rêve" is not sung as one more syllable.
        if (script == UnicodeScript.LATIN && groups > 1 && SILENT_END.containsMatchIn(plain)) groups--
        return groups.coerceAtLeast(1).toFloat()
    }

    private fun Char.isSpaceless() = UnicodeScript.of(code) in SPACELESS

    private const val UNKNOWN_SPAN_MS = 4_000L
    private const val USUAL_PACE_MS = 260f
    private const val MIN_PACE_MS = 110f
    private const val MAX_PACE_MS = 650f
    private const val SLOWER = 1.35f
    private const val HELD_AT_END = 0.5f
    private const val PAUSE = 0.45f
    private const val PAUSES = ",;:.!?…、。，！？"
    private const val SMALL_KANA = "ゃゅょっぁぃぅぇぉャュョッァィゥェォー"
    private val WORD = Regex("""\s*\S+\s*""")
    private val SILENT_END = Regex("[^aeiouy]es?$")
    private val SPACELESS = setOf(UnicodeScript.HAN, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.THAI, UnicodeScript.LAO, UnicodeScript.KHMER)
    private val VOWELS = mapOf(UnicodeScript.LATIN to "aeiouyæœøı", UnicodeScript.CYRILLIC to "аеёиоуыэюяіїє", UnicodeScript.GREEK to "αεηιουω")
}
