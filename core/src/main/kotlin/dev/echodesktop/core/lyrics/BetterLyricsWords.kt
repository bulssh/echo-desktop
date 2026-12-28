package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.StringReader
import java.net.URLEncoder
import javax.xml.parsers.DocumentBuilderFactory

/** Timed text (TTML) as music services write it: a `p` per line, a `span` per word or syllable. */
object TimedText {
    /**
     * Lines of [xml] with their words; null when it cannot be read or, with [wordsOnly], when no line has word times:
     * each line is then one single word.
     */
    fun parse(xml: String, wordsOnly: Boolean = true): List<List<Lyrics.Item>>? = runCatching {
        val factory = DocumentBuilderFactory.newInstance()
        // No outside file is ever read for a text that comes from the network.
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        factory.isExpandEntityReferences = false
        val document = factory.newDocumentBuilder().apply { setErrorHandler(null) }.parse(org.xml.sax.InputSource(StringReader(xml)))
        val all = document.getElementsByTagName("p")
        val lines = (0 until all.length).map { all.item(it) as Element }.mapNotNull(::line)
        lines.takeIf { found -> if (wordsOnly) found.any { it.size > 1 } else found.isNotEmpty() }
    }.getOrNull()

    private fun line(p: Element): List<Lyrics.Item>? {
        val words = mutableListOf<Lyrics.Item>()
        for (node in p.childNodes.list()) {
            val space = node.nodeType == Node.TEXT_NODE && node.textContent.isNotEmpty() && node.textContent.isBlank()
            if (space && words.isNotEmpty()) words[words.lastIndex] = words.last().let { it.copy(text = it.text.trimEnd() + " ") }
            val span = node as? Element ?: continue
            // Backing vocals overlap the line, translations repeat it.
            if (span.hasAttribute("ttm:role")) continue
            val start = time(span.getAttribute("begin")) ?: continue
            words += Lyrics.Item(span.textContent, start, time(span.getAttribute("end")) ?: start)
        }
        if (words.isNotEmpty()) return words
        val start = time(p.getAttribute("begin")) ?: return null
        val text = p.textContent.trim().ifEmpty { return null }
        return listOf(Lyrics.Item(text, start, time(p.getAttribute("end")) ?: start))
    }

    /** `00:01:30.500`, `1:16.656`, `9.73` or `9.73s`. */
    internal fun time(text: String): Long? {
        val parts = text.removeSuffix("s").split(':').map { it.toDoubleOrNull() ?: return null }
        return (parts.fold(0.0) { total, part -> total * 60 + part } * 1000).let(Math::round)
    }

    private fun org.w3c.dom.NodeList.list() = (0 until length).map(::item)
}

/** QRC: `[line start,length]word(start,length)word(start,length)`, in milliseconds. */
object QrcText {
    private val LINE = Regex("""^\[(\d+),\d+](.*)$""")
    private val WORD = Regex("""(.*?)\((\d+),(\d+)\)""")
    private val CREDIT = Regex("""^[^:：]{1,40}[:：]""")

    fun parse(content: String): List<List<Lyrics.Item>>? = content.lineSequence().mapNotNull { LINE.find(it.trim()) }
        .map { line -> WORD.findAll(line.groupValues[2]).map { w -> Lyrics.Item(w.groupValues[1], w.groupValues[2].toLong(), w.groupValues[2].toLong() + w.groupValues[3].toLong()) }.toList() }
        .filter { it.isNotEmpty() }.toList()
        // The title, then the authors, come before the song.
        .let { all -> all.drop(all.take(MAX_CREDITS).indexOfLast { line -> CREDIT.containsMatchIn(line.joinToString("") { it.text }) } + 1) }
        .takeIf { found -> found.any { it.size > 1 } }

    private const val MAX_CREDITS = 12
}

/**
 * Better Lyrics (https://betterlyrics.org), the database of the lyrics extension of that name, which only
 * hands over the times of the lines. Songs already known there are answered without a key. [get] gives a page, or null.
 */
class BetterLyricsWords(private val server: String = "https://api.betterlyrics.org", private val get: suspend (url: String) -> String?) : WordSource {
    override val name = "Better Lyrics"

    override suspend fun find(track: Track, durationMs: Long?): FoundLyrics? = ask(track, durationMs, wordsOnly = true)

    /** The same, with the times of the lines alone when those of the words are not known. */
    suspend fun any(track: Track, durationMs: Long?): FoundLyrics? = ask(track, durationMs, wordsOnly = false)

    private suspend fun ask(track: Track, durationMs: Long?, wordsOnly: Boolean): FoundLyrics? {
        val artists = track.artists.map { it.name }.filter { it.isNotBlank() }
        val artist = artists.firstOrNull() ?: return null
        val seconds = durationMs?.takeIf { it > 0 }?.let { "&d=${(it + 500) / 1000}" }.orEmpty()
        val song = "s=${encoded(track.title)}&a=${encoded(artist)}"
        val album = track.album?.title?.takeIf { it.isNotBlank() }?.let { "&al=${encoded(it)}" }.orEmpty()
        // The answers are kept there under the exact question: with the album, then without it.
        for (question in listOf(song + album + seconds, song + seconds, song).distinct()) {
            text(get("$server/getLyrics?$question"), "ttml")?.let { TimedText.parse(it, wordsOnly) }?.let { return found(it) }
        }
        return text(get("$server/qq/getLyrics?$song$seconds"), "lyrics")?.let(QrcText::parse)?.let(::found)
    }

    private fun found(words: List<List<Lyrics.Item>>): FoundLyrics {
        val sung = Lyrics.WordByWord(words)
        return FoundLyrics(name, sung.toLines(), sung.toWords()?.takeIf { lines -> lines.any { it.size > 1 } })
    }

    private fun text(page: String?, field: String): String? =
        page?.let { (Json.parseToJsonElement(it).jsonObject[field] as? JsonPrimitive)?.contentOrNull }

    private fun encoded(text: String) = URLEncoder.encode(text, Charsets.UTF_8)
}
