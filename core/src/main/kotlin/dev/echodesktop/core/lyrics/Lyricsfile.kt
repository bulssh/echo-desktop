package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Lyricsfile (https://github.com/tranxuanthang/lyricsfile): lines and, for some songs, words with their times.
 * Only the part of YAML that such a file uses is read: lists of `text`, `start_ms`, `end_ms` and `words`.
 */
object Lyricsfile {
    private class Entry { var text: String? = null; var start = -1L; var end = -1L; val words = mutableListOf<Entry>() }

    /** Lines of [content] with their words; null when it cannot be read or when no line has word times. */
    fun parse(content: String): List<List<Lyrics.Item>>? {
        val lines = mutableListOf<Entry>()
        var inLines = false
        var lineIndent = -1
        var wordIndent = -1
        var current: Entry? = null
        for (raw in content.lineSequence()) {
            if (raw.isBlank() || raw.trimStart().startsWith("#")) continue
            var indent = raw.length - raw.trimStart().length
            var body = raw.trim()
            if (indent == 0 && !body.startsWith("-")) { inLines = body == "lines:"; lineIndent = -1; continue }
            if (!inLines) continue
            if (body.startsWith("- ")) {
                if (lineIndent < 0) lineIndent = indent
                current = Entry()
                if (indent <= lineIndent) { lines += current; wordIndent = -1 } else {
                    if (wordIndent < 0) wordIndent = indent
                    if (indent != wordIndent) return null
                    lines.lastOrNull()?.words?.add(current)
                }
                body = body.drop(2).trim(); indent += 2
            }
            // Back to the fields of the line, after its words.
            if (wordIndent >= 0 && indent <= wordIndent) current = lines.lastOrNull()
            val entry = current ?: continue
            val value = body.substringAfter(':', "").trim()
            when (body.substringBefore(':')) {
                "text" -> entry.text = scalar(value) ?: return null
                "start_ms" -> entry.start = value.toLongOrNull() ?: return null
                "end_ms" -> entry.end = value.toLongOrNull() ?: -1
            }
        }
        return lines.filter { it.start >= 0 }.takeIf { all -> all.any { it.words.isNotEmpty() } }?.map { line ->
            val words = line.words.filter { it.start >= 0 && it.text != null }
            words.mapIndexed { i, w ->
                val next = words.getOrNull(i + 1)?.start ?: line.end
                Lyrics.Item(w.text.orEmpty(), w.start, if (w.end > w.start) w.end else maxOf(next, w.start + 1))
            }.ifEmpty { listOf(Lyrics.Item(line.text.orEmpty(), line.start, maxOf(line.end, line.start))) }
        }
    }

    /** A text between quotes or not. Texts written over several lines (`|`, `>`) are not read. */
    private fun scalar(value: String): String? = when {
        value.length >= 2 && value.startsWith("'") && value.endsWith("'") -> value.substring(1, value.length - 1).replace("''", "'")
        value.length >= 2 && value.startsWith("\"") && value.endsWith("\"") -> runCatching { (Json.parseToJsonElement(value) as JsonPrimitive).content }.getOrNull()
        value.startsWith("|") || value.startsWith(">") || value.startsWith("'") || value.startsWith("\"") -> null
        else -> value
    }
}

/**
 * LRCLIB, an open database without an account: many of its songs have the times of the words. The same song is often
 * there several times, and only some of its entries have them. [get] gives a page, or null.
 */
class LrclibWords(private val get: suspend (url: String) -> String?) : WordSource {
    override val name = "LRCLIB"

    /** The last question and its answer: the lines and the words of a track come from the same one. */
    @Volatile private var last: Pair<String, JsonObject>? = null

    override suspend fun find(track: Track, durationMs: Long?, suits: (FoundLyrics) -> Boolean): FoundLyrics? {
        val exact = ask(track, durationMs)
        exact?.let(::words)?.takeIf(suits)?.let { return it }
        val tried = mutableSetOf(exact?.text("id"))
        for (question in questions(track)) {
            // Another version is told apart by its length only.
            val (all, close) = others(question, track, durationMs?.takeIf { it > 0 } ?: return null) ?: return null
            for (id in close) {
                if (tried.size > MAX_TRIES || !tried.add(id)) continue
                get("$ADDRESS/get/$id")?.let { words(Json.parseToJsonElement(it).jsonObject) }?.takeIf(suits)?.let { return it }
            }
            if (all < FULL_LIST) return null
        }
        return null
    }

    override suspend fun lines(track: Track, durationMs: Long?): FoundLyrics? {
        val text = ask(track, durationMs)?.text("syncedLyrics") ?: return null
        return FoundLyrics(name, LrcFiles.parse(text)).takeIf { it.timed }
    }

    private fun words(answer: JsonObject): FoundLyrics? {
        if (!answer.says("hasWordSync")) return null
        val words = answer.text("lyricsfile")?.let(Lyricsfile::parse) ?: return null
        val sung = Lyrics.WordByWord(words)
        return FoundLyrics(name, sung.toLines(), sung.toWords())
    }

    private suspend fun ask(track: Track, durationMs: Long?): JsonObject? {
        val artist = artist(track) ?: return null
        val seconds = durationMs?.takeIf { it > 0 }?.let { "&duration=${(it + 500) / 1000}" }.orEmpty()
        val url = "$ADDRESS/get?track_name=${encoded(track.title)}&artist_name=${encoded(artist)}$seconds"
        last?.takeIf { it.first == url }?.let { return it.second }
        return get(url)?.let { Json.parseToJsonElement(it).jsonObject }?.also { last = url to it }
    }

    /** The list stops at [FULL_LIST] entries: for a very well-known song, the album brings others. */
    private fun questions(track: Track): List<String> {
        val artist = artist(track) ?: return emptyList()
        val song = "track_name=${encoded(plain(track.title))}&artist_name=${encoded(artist)}"
        val album = track.album?.title?.takeIf { it.isNotBlank() }?.let { "$song&album_name=${encoded(plain(it))}" }
        return listOfNotNull(song, album)
    }

    /** How many entries [question] has, and those that have the times of the words, from the closest [length]. The list is light: it holds no lyrics. */
    private suspend fun others(question: String, track: Track, length: Long): Pair<Int, List<String>>? {
        val all = (Json.parseToJsonElement(get("$ADDRESS/v2/search?$question") ?: return null) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        return all.size to all.asSequence()
            .filter { it.says("hasWordSync") && !it.says("instrumental") }
            .filter { LyricsMatch.check(track, Lyrics("", it.text("trackName").orEmpty(), it.text("artistName")), name) == LyricsMatch.Result.Same }
            .mapNotNull { entry ->
                val gap = abs((entry.text("duration")?.toDoubleOrNull() ?: return@mapNotNull null) * 1000 - length)
                entry.text("id")?.takeIf { gap <= MAX_GAP_MS }?.let { it to gap }
            }.sortedBy { it.second }.map { it.first }.toList()
    }

    private fun plain(title: String) = title.replace(VERSION, "").trim().ifEmpty { title }
    private fun artist(track: Track) = track.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() }
    private fun JsonObject.text(field: String) = (this[field] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.says(field: String) = (this[field] as? JsonPrimitive)?.booleanOrNull == true
    private fun encoded(text: String) = URLEncoder.encode(text, Charsets.UTF_8)

    private companion object {
        const val ADDRESS = "https://lrclib.net/api"
        const val MAX_GAP_MS = 2_500.0
        const val MAX_TRIES = 3
        const val FULL_LIST = 20

        /** What stores add to a title: "(2011 Remaster)", "[feat. Ann]", "- Remastered 2009". */
        val VERSION = Regex("""\s*[(\[][^)\]]*[)\]]|\s+-\s+[^-]*(remaster|version|edit|mix)[^-]*$""", RegexOption.IGNORE_CASE)
    }
}
