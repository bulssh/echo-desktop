package dev.echodesktop.core.lyrics.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.WordTimes
import kotlin.random.Random

/**
 * Places lyrics on a song while its sounds come in. Lines that have a time get those of their words. Lines without any
 * are found by their text alone; they are only given when the voice agrees with them far better than with the same
 * text in the wrong order, since the lyrics may be those of another song.
 */
class LyricsFollower private constructor(private val lines: List<Lyrics.Item>, private val language: SungLanguage, private val frameMs: Double) {
    /** The lines, with a start when it is known, and their words; a line without words was not heard well enough, or not yet. */
    class Heard(val lines: List<Lyrics.Item>, val words: List<List<Lyrics.Item>>)

    private val timed = lines.any { it.startTime >= 0 }
    private val aligner = if (timed) WordAligner(lines, language) else null

    /** Numbers of the lines that are sung: no empty ones, and no "[Chorus]". */
    private val sung = lines.indices.filter { !HEADER.matches(lines[it].text.trim()) && lines[it].text.any(Char::isLetterOrDigit) }

    /** How many lines can have words: empty ones and titles such as "[Chorus]" never do. */
    val sungLines: Int get() = sung.size
    private val placer = if (timed) null else TextPlacer(sung.map { lines[it].text }, language)
    private val disorders = if (timed) emptyList() else disorders(sung.map { lines[it].text }).map { TextPlacer(it, language) }
    private val sounds = ArrayList<FloatArray>()
    private val found = HashMap<Triple<Int, Long, Long>, List<Lyrics.Item>>()
    private var accepted = false

    fun add(raw: List<FloatArray>) {
        raw.mapTo(sounds) { Phonemes.heard(it, language, exact = true) }
        if (placer == null) return
        val frames = raw.map { Phonemes.heard(it, language, exact = false) }
        placer.add(frames)
        disorders.forEach { it.add(frames) }
    }

    /** How much better than the best disordered text the real one goes with the song, for each of its sounds; null with lines that have times. */
    val sureness: Float? get() = placer?.let { (it.score - disorders.maxOf { d -> d.score }) / it.sounds }

    /** What is known so far; null while nothing is. Once the song has [ended], null means that these are not its lyrics. */
    fun heard(ended: Boolean): Heard? {
        val heard = HeardSounds(sounds, frameMs)
        if (aligner != null) return Heard(lines, aligner.words(heard, ended)).takeIf { h -> h.words.any { it.isNotEmpty() } }
        val placed = placer!!.placed(ended)
        if (placed.size < FEWEST_LINES) return null
        val better = placer.score - disorders.maxOf { it.score }
        accepted = when {
            ended -> better >= SURE * placer.sounds
            accepted -> better >= STILL_SURE * placed.sumOf { it.sounds }
            else -> better >= maxOf(SURE_EARLY * placed.sumOf { it.sounds }, LEAST_EARLY)
        }
        if (!accepted) return null
        return spread(placed, heard)
    }

    private fun spread(placed: List<TextPlacer.Placed>, heard: HeardSounds): Heard {
        val songMs = (heard.frames.size * frameMs).toLong()
        val starts = placed.map { (it.from * frameMs).toLong() }
        val timedLines = placed.mapIndexed { n, p -> Lyrics.Item(lines[sung[p.line]].text, starts[n], starts.getOrNull(n + 1) ?: songMs.coerceAtLeast(starts[n] + 1)) }
        val likely = WordTimes.complete(timedLines, null)!!
        val words = MutableList(lines.size) { emptyList<Lyrics.Item>() }
        val out = lines.map { Lyrics.Item(it.text, -1, -1) }.toMutableList()
        for ((n, p) in placed.withIndex()) {
            val line = timedLines[n]
            val around = placed.subList((n - 1).coerceAtLeast(0), (n + 2).coerceAtMost(placed.size))
            val clear = around.map { it.fit }.average() < CLEAR
            val exact = if (clear) found.getOrPut(Triple(p.line, line.startTime, line.endTime)) { WordAligner.known(likely[n], line.endTime - line.startTime, heard, Phonemes.languageOf(line.text, language)) } else emptyList()
            // Heard badly: the line lights up as a whole, without claiming to know its words.
            words[sung[p.line]] = exact.ifEmpty { listOf(Lyrics.Item(line.text, line.startTime, likely[n].lastOrNull()?.endTime ?: line.endTime)) }
            out[sung[p.line]] = line.copy(startTime = words[sung[p.line]].first().startTime)
        }
        // An empty line starts when the voice stops, and "[Chorus]" with the chorus.
        for (i in lines.indices) if (i !in sung) {
            val before = words.getOrNull(i - 1)?.lastOrNull()?.endTime
            val after = (i + 1 until lines.size).firstOrNull { it in sung }?.let { out[it].startTime } ?: -1
            val at = if (lines[i].text.isBlank() && before != null) before else after
            if (after >= 0 && at in 0..after) out[i] = Lyrics.Item(lines[i].text, at, after)
        }
        return Heard(out, words)
    }

    companion object {
        /** Null when the words cannot be turned into sounds: another alphabet. */
        fun of(lines: List<Lyrics.Item>, frameMs: Double, language: SungLanguage? = language(lines)): LyricsFollower? =
            language?.let { LyricsFollower(lines, it, frameMs) }

        private fun language(lines: List<Lyrics.Item>) = Phonemes.language(lines.filterNot { HEADER.matches(it.text.trim()) }.map { it.text })

        private val HEADER = Regex("""\[.*]""")
        private const val FEWEST_LINES = 3

        /** The same words in the wrong order: how well any text of that kind can seem to go with the song. */
        private fun disorders(text: List<String>) =
            listOf(text.reversed(), text.drop(text.size / 2) + text.take(text.size / 2)) + (1..4).map { text.shuffled(Random(it)) }

        // Chosen on 79 annotated songs, each with its own lyrics and with those of ten others (docs/PAROLES.md).
        /** How much better than the best disordered text the real one has to be, for each sound: in the whole song, then in its beginning. */
        private const val SURE = 0.12f
        private const val SURE_EARLY = 0.5f
        private const val STILL_SURE = 0.15f
        private const val LEAST_EARLY = 110f

        /** Loss for each sound, over three lines, above which the words are not to be trusted. */
        private const val CLEAR = 3.5
    }
}
