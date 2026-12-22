package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import java.io.File

/** Turns any lyric format into timed lines (-1 times for plain lyrics). */
fun Lyrics.Lyric.toLines(): List<Lyrics.Item> = when (this) {
    is Lyrics.Simple -> text.lines().map { Lyrics.Item(it, -1, -1) }
    is Lyrics.Timed -> list
    is Lyrics.WordByWord -> list.mapNotNull { words ->
        if (words.isEmpty()) null else Lyrics.Item(words.joinToString("") { it.text }, words.first().startTime, words.last().endTime)
    }
}

/** Lyrics found for a track, with the name of the extension that gave them. */
data class FoundLyrics(val source: String, val lines: List<Lyrics.Item>) {
    val timed: Boolean get() = lines.any { it.startTime >= 0 }
}

/**
 * Lyrics saved next to audio files as standard `.lrc` files, so downloaded tracks keep their
 * (synced) lyrics offline and other players can read them too.
 */
object LrcFiles {
    /** Bigger files are not lyrics: refuse them instead of loading them in memory. */
    private const val MAX_BYTES = 512 * 1024
    private val TIME = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun sidecar(audio: File): File = File(audio.parentFile, audio.nameWithoutExtension + ".lrc")

    fun format(lines: List<Lyrics.Item>): String = buildString {
        val timed = lines.any { it.startTime >= 0 }
        for (line in lines) {
            val text = line.text.replace('\r', ' ').replace('\n', ' ')
            if (timed && line.startTime >= 0) {
                val ms = line.startTime
                append("[%02d:%02d.%02d]".format(ms / 60_000, (ms / 1000) % 60, (ms % 1000) / 10))
            }
            append(text).append('\n')
        }
    }

    fun parse(content: String): List<Lyrics.Item> {
        val stamped = mutableListOf<Pair<Long, String>>()
        val plain = mutableListOf<String>()
        for (raw in content.lineSequence()) {
            val line = raw.trimEnd('\r')
            val times = TIME.findAll(line).toList()
            // Leading time tags only: "[00:12.30][01:02.00]text" gives the same text at both times.
            var rest = line
            val starts = mutableListOf<Long>()
            for (m in times) {
                if (!rest.startsWith(m.value)) break
                val (min, sec, frac) = m.destructured
                val fraction = frac.padEnd(3, '0').take(3).ifEmpty { "0" }.toLong()
                starts += min.toLong() * 60_000 + sec.toLong() * 1000 + fraction
                rest = rest.removePrefix(m.value)
            }
            when {
                starts.isNotEmpty() -> starts.forEach { stamped += it to rest.trim() }
                Regex("""^\[[a-zA-Z#]+:.*]$""").matches(line.trim()) -> Unit // [ar:...] metadata
                else -> plain += line
            }
        }
        if (stamped.isEmpty()) return plain.dropLastWhile { it.isBlank() }.map { Lyrics.Item(it, -1, -1) }
        val sorted = stamped.sortedBy { it.first }
        return sorted.mapIndexed { i, (start, text) ->
            Lyrics.Item(text, start, sorted.getOrNull(i + 1)?.first ?: (start + 5000))
        }
    }

    /** Lyrics saved next to [audio], or null. Never throws. */
    fun read(audio: File): List<Lyrics.Item>? = runCatching {
        val file = sidecar(audio)
        if (!file.isFile || file.length() > MAX_BYTES) return null
        parse(file.readText()).takeIf { lines -> lines.any { it.text.isNotBlank() } }
    }.getOrNull()

    /** Saves [lines] next to [audio]; written to a temporary file first so a crash never leaves half a file. */
    fun write(audio: File, lines: List<Lyrics.Item>): File {
        val target = sidecar(audio)
        val tmp = File(target.parentFile, target.name + ".part")
        tmp.writeText(format(lines))
        if (!tmp.renameTo(target)) {
            target.delete()
            check(tmp.renameTo(target)) { "Cannot save ${target.name}" }
        }
        return target
    }
}

object LyricsFetcher {
    /** BetterLyrics gives synced lyrics: always ask it first. */
    fun preferred(sources: List<Extension<*>>): List<Extension<*>> =
        sources.sortedBy { if (it.id.contains("betterlyrics", true) || it.name.contains("betterlyrics", true) || it.name.contains("better lyrics", true)) 0 else 1 }

    /** First lyrics found for [track] in [sources] order; with [wantTimed], keeps looking for synced ones. */
    suspend fun fetch(sources: List<Extension<*>>, extensionId: String, track: Track, wantTimed: Boolean = false): FoundLyrics? {
        var fallback: FoundLyrics? = null
        for (ext in sources) {
            val lines = ext.getIf<LyricsClient, List<Lyrics.Item>?> {
                val first = searchTrackLyrics(extensionId, track).pagedDataOfFirst().loadPage(null).data.firstOrNull()
                    ?: return@getIf null
                val full = if (first.lyrics == null) loadLyrics(first) else first
                full.lyrics?.toLines()
            }.getOrNull()
            if (lines.isNullOrEmpty()) continue
            val found = FoundLyrics(ext.name, lines)
            if (!wantTimed || found.timed) return found
            if (fallback == null) fallback = found
        }
        return fallback
    }
}
