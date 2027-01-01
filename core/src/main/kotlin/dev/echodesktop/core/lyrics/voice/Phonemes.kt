package dev.echodesktop.core.lyrics.voice

import java.text.Normalizer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Languages whose spelling can be turned into sounds. The sound model has only heard the first five, but the others are
 * made of much the same sounds. [Other] is any language in Latin letters, read as they are written in most of them.
 */
enum class SungLanguage(val isLearnt: Boolean = false) {
    English(true), French(true), German(true), Italian(true), Spanish(true), Dutch, Portuguese, Catalan, Romanian, Swedish, Danish, Norwegian, Polish, Other
}

/**
 * Sounds of a word, from its spelling. Rough on purpose: the voice only has to be recognised well enough to
 * place words that are already known, in the right order and between two known moments.
 */
object Phonemes {
    /** The sounds of the model, in its order; a word boundary comes after them, then any other sound, then silence. */
    private val ALL = (
        "a aɪ aʊ b d dʒ e ee eɪ eː f h i iː j k l m n o oʊ oː p r s ss t ts tʃ tː u uː v w x y z æ ç ð ŋ ɐ ɑː ɑːɹ ɑ̃ " +
            "ɔ ɔː ɔ̃ ə ɚ ɛ ɛ̃ ɜ ɜː ɡ ɣ ɪ ɲ ɹ ɾ ʁ ʃ ʊ ʊɹ ʌ ʒ ʝ β θ"
        ).split(' ')
    private val ID = ALL.withIndex().associate { (i, name) -> name to i }

    const val SPACE = 69
    const val OTHER = 70
    const val SILENCE = 71
    const val CLASSES = 72

    /** Language of [lines], from their most common words and accents; null when the text is not in Latin letters. */
    fun language(lines: List<String>): SungLanguage? {
        val text = lines.joinToString("\n").lowercase()
        val letters = text.count { it.isLetter() }
        if (letters == 0 || text.count { it.isLetter() && Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN } < letters * 0.7) return null
        val words = words(text)
        val score = SungLanguage.entries.associateWith { likeness(text, words, it) }
        val best = score.maxBy { it.value }
        return when {
            words.size < FEW_WORDS -> if (best.value > 0) best.key else SungLanguage.English
            best.value >= words.size * LEAST_SCORE -> best.key
            else -> SungLanguage.Other
        }
    }

    /** A word that many languages have says little. */
    private fun likeness(text: String, words: List<String>, language: SungLanguage): Double =
        words.sumOf { word -> if (isCommon(word, language)) WEIGHT.getValue(word) else 0.0 } + text.count { it in Spellings.ACCENTS[language].orEmpty() } * ACCENT

    /** Language of one [line] of a song in [main]: many songs have a few lines in another one, most often in English. */
    fun languageOf(line: String, main: SungLanguage): SungLanguage {
        val text = line.lowercase()
        val words = words(text)
        val score = SungLanguage.entries.associateWith { likeness(text, words, it) }
        val best = score.maxBy { it.value }
        return if (best.value >= OTHER_LANGUAGE && best.value >= 2 * score.getValue(main) + OTHER_LANGUAGE) best.key else main
    }

    private fun words(text: String) = WORD.findAll(text.replace('’', '\'')).map { it.value }.toList()

    private fun isCommon(word: String, language: SungLanguage) = Spellings.COMMON[language]?.contains(word) == true

    /** Whether [lines] are written in one of these languages, rather than in another one spelled with Latin letters. */
    fun isWrittenIn(lines: List<String>): Boolean {
        val language = language(lines) ?: return false
        val words = words(lines.joinToString("\n").lowercase())
        return words.count { isCommon(it, language) } >= words.size * COMMON_SHARE
    }

    /** Sounds of [word] as numbers of the model; empty for signs alone. */
    fun of(word: String, language: SungLanguage): IntArray {
        val clean = Normalizer.normalize(word, Normalizer.Form.NFC).lowercase().replace('’', '\'').filter { it.isLetter() || it == '\'' }.trim('\'')
        if (clean.isEmpty()) return if (word.any { it.isDigit() }) IntArray(2 * word.count { it.isDigit() }) { OTHER } else IntArray(0)
        val known = if (language == SungLanguage.English) Spellings.ENGLISH_WORDS[clean] else null
        val sounds = known ?: spelled(clean, RULES.getValue(language))
        return if (sounds.isEmpty()) intArrayOf(OTHER) else IntArray(sounds.size) { ID[sounds[it]] ?: OTHER }
    }

    /**
     * Sounds that the model takes for one another when it has not learnt the language: it was trained on five of them, and
     * hears the vowels and the r of the others through those.
     */
    private val ALIKE: Array<IntArray> = run {
        val groups = (
            "a=ɑː æ ɐ ʌ;ɑː=a ɐ ɔ ʌ;æ=a ɛ ɐ;ɐ=a ə ʌ;ʌ=ə a ɐ ɔ;e=ɛ eɪ eː ee ɪ;ɛ=e æ eɪ eː ə;eː=e eɪ ɛ ɪ iː;eɪ=e eː ɛ ɪ;i=iː ɪ;iː=i ɪ;ɪ=i iː ə e;" +
                "o=oʊ oː ɔ ɔː;oː=o oʊ ɔ ɔː;oʊ=o oː ɔ;ɔ=o ɔː ɑː oː;ɔː=ɔ o oː;u=uː ʊ oː;uː=u ʊ y;ʊ=u uː;y=uː i iː u ʊ;ə=ɛ ɐ ʌ ɜ ɜː ɚ e ɪ;ɜ=ə ɚ ɜː;aɪ=a;aʊ=a ɔ;" +
                "ɑ̃=ɐ a ɑː ɔ̃;ɔ̃=ɔ o oʊ oː;ɛ̃=ɛ e eɪ;r=ɹ ɾ ʁ ɚ;ɾ=ɹ r ʁ d;ʁ=ɹ ɾ r x;b=β p v;β=b v;v=w β f;w=v u uː;d=ð ɾ t;ð=d l;ɡ=ɣ k;ɣ=x h ɡ ʁ;x=h ç ɣ ʁ k;ç=ʃ x h;h=x;" +
                "ʃ=ç ʒ tʃ s;ʒ=ʃ dʒ z;tʃ=ʃ ts dʒ t;dʒ=tʃ ʒ d;s=z ss ts θ;z=s;n=ŋ ɲ m;ŋ=n ɡ;ɲ=n j;m=n;j=ʝ i iː;ʝ=j dʒ;t=d ts tː;k=ɡ;p=b;ts=s t z;f=v;θ=s f t"
            ).split(';').associate { it.substringBefore('=') to it.substringAfter('=').split(' ') }
        Array(CLASSES) { id -> ALL.getOrNull(id)?.let { groups[it] }.orEmpty().map(ID::getValue).toIntArray() }
    }

    /**
     * What was heard in one [frame] of a song in [language], each sound being helped by those it is taken for. This finds the
     * lines better. Inside a line, the words of a language that the model knows are better placed [exact]ly as heard.
     */
    fun heard(frame: FloatArray, language: SungLanguage, exact: Boolean): FloatArray {
        if (exact && language.isLearnt) return frame
        val share = if (language.isLearnt) SHARE_LEARNT else SHARE
        return FloatArray(CLASSES) { id -> ALIKE[id].fold(exp(frame[id])) { sum, other -> sum + exp(frame[other]) * share }.let { ln(it.coerceAtLeast(1e-9f)) } }
    }

    private class Rule(val before: String, val letters: String, val after: String, val sounds: List<String>)

    private fun rules(text: String): Map<Char, List<Rule>> = text.trim().split(Regex("\\s*[;\\n]\\s*")).filter { it.isNotBlank() }.map { line ->
        val (left, right) = line.split('=', limit = 2)
        val open = left.indexOf('(')
        val close = left.indexOf(')')
        val bare = open < 0
        Rule(
            if (bare) "" else left.substring(0, open).trim(), if (bare) left.trim() else left.substring(open + 1, close),
            if (bare) "" else left.substring(close + 1).trim(), right.trim().split(' ').filter { it.isNotEmpty() },
        )
    }.groupBy { it.letters.first() }.mapValues { (_, all) ->
        // The longest first, then those that ask for the most around them.
        all.sortedByDescending { it.letters.length * 10 + it.before.length + it.after.length }
    }

    private fun spelled(word: String, rules: Map<Char, List<Rule>>): List<String> {
        val out = mutableListOf<String>()
        var at = 0
        while (at < word.length) {
            val rule = rules[word[at]]?.firstOrNull { word.startsWith(it.letters, at) && after(word, at + it.letters.length, it.after) && before(word, at, it.before) }
            if (rule == null) {
                // An accent that the language does not have: the letter under it.
                val plain = Normalizer.normalize(word[at].toString(), Normalizer.Form.NFD).first()
                if (plain != word[at]) rules[plain]?.lastOrNull { it.before.isEmpty() && it.after.isEmpty() && it.letters.length == 1 }?.let { out += it.sounds }
                at++
            } else {
                out += rule.sounds
                at += rule.letters.length
            }
        }
        return out.filterIndexed { i, sound -> i == 0 || sound != out[i - 1] }
    }

    private fun after(word: String, from: Int, pattern: String): Boolean {
        var at = from
        for (item in items(pattern)) {
            if (!matches(word.getOrNull(at), item)) return false
            at++
        }
        return true
    }

    private fun before(word: String, to: Int, pattern: String): Boolean {
        var at = to - 1
        for (item in items(pattern).asReversed()) {
            if (!matches(word.getOrNull(at), item)) return false
            at--
        }
        return true
    }

    private fun items(pattern: String): List<String> = if (pattern.isEmpty()) emptyList() else ITEM.findAll(pattern).map { it.value }.toList()

    private fun matches(letter: Char?, item: String): Boolean = when (item) {
        "^", "$" -> letter == null || letter == '\''
        "V" -> letter != null && letter in VOWELS
        "C" -> letter != null && letter.isLetter() && letter !in VOWELS
        else -> if (item.startsWith("[")) letter != null && item.indexOf(letter) in 1 until item.length - 1 else letter == item[0]
    }

    private val ITEM = Regex("""\[[^]]*]|.""")
    private val WORD = Regex("""\p{L}+('\p{L}+)?""")
    private const val COMMON_SHARE = 0.18
    private const val VOWELS = "aeiouyàâäáãåăąéèêëęěíîïìıóôöòõőøúùûüůűœæý"

    /** Less than this for each word, in a text of some length: the language is none of those that are known. */
    private const val LEAST_SCORE = 0.15
    private const val FEW_WORDS = 20
    private const val ACCENT = 0.3

    /** A line is in another language than the song with two or three words that are hardly found elsewhere. */
    private const val OTHER_LANGUAGE = 1.2

    // Chosen on 79 annotated songs in four languages and on speech in nineteen (docs/PAROLES.md).
    /** What a sound that is often taken for another one counts for in its favour. */
    private const val SHARE = 0.5f
    private const val SHARE_LEARNT = 0.2f

    private val WEIGHT: Map<String, Double> = Spellings.COMMON.values.flatten().groupingBy { it }.eachCount().mapValues { 1 / sqrt(it.value.toDouble()) }

    private val RULES by lazy { Spellings.RULES.mapValues { rules(it.value) } }
}
