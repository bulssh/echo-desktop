package dev.echodesktop.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.core.lyrics.voice.WordAligner
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Times of the words of a song that is on this computer, found by listening to it. Done once for a song and its
 * text, then kept in [folder]. One song at a time, on a thread that gives way to everything else.
 */
class HeardWords(
    private val folder: File,
    private val listener: VoiceListener,
    /** Writes the sound of a file as [RawSoundFile] reads it; false when it cannot. */
    private val decode: (audio: File, target: File, stopped: () -> Boolean) -> Boolean,
) {
    private val log = LoggerFactory.getLogger(HeardWords::class.java)
    private val thread: CoroutineDispatcher by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "voice-listener").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }.asCoroutineDispatcher()
    }

    /**
     * [lyrics] with the words of [audio] at their times, and the lines that start with them; null when they cannot be
     * found. With [onlyKept], a song that was not listened to yet stays so.
     */
    suspend fun find(audio: File, lyrics: FoundLyrics, durationMs: Long?, onlyKept: Boolean = false): FoundLyrics? {
        if (!lyrics.timed || durationMs == null || durationMs !in 1..LONGEST_MS) return null
        return withContext(thread) {
            val kept = File(folder, key(audio, lyrics.lines))
            val words = read(kept, lyrics.lines) ?: if (onlyKept || !listener.isAvailable) null else try {
                listen(audio, lyrics.lines, coroutineContext.job::isCancelled)?.also { write(kept, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Cannot listen to {}", audio.name, e)
                null
            } catch (e: LinkageError) {
                // The library of the models, missing or refused by Windows.
                log.warn("Cannot listen to songs on this computer: {}", e.toString())
                null
            }
            words?.let { lyrics.copy(lines = started(lyrics.lines, it), words = it) }
        }
    }

    private fun listen(audio: File, lines: List<Lyrics.Item>, stopped: () -> Boolean): List<List<Lyrics.Item>>? {
        if (stopped()) return null
        val start = System.nanoTime()
        folder.mkdirs()
        val raw = File(folder, RAW)
        try {
            if (!decode(audio, raw, stopped)) return null
            val decoded = System.nanoTime()
            val sounds = RawSoundFile(raw).use { listener.listen(it, stopped) } ?: return null
            val words = WordAligner.align(lines, sounds)
            log.info("Words heard in {}: {} of {} lines, decoded in {} ms, heard in {} ms", audio.name, words?.count { it.isNotEmpty() } ?: 0, lines.size,
                (decoded - start) / 1_000_000, (System.nanoTime() - decoded) / 1_000_000)
            // Nothing found is worth keeping too: the song is not listened to again for nothing.
            return words ?: lines.map { emptyList() }
        } finally {
            raw.delete()
        }
    }

    /** The lines start with their first word: the source may have them a little early or late. */
    private fun started(lines: List<Lyrics.Item>, words: List<List<Lyrics.Item>>): List<Lyrics.Item> {
        val starts = lines.mapIndexed { i, line -> words[i].firstOrNull()?.startTime ?: line.startTime }
        // Never out of order: a line that would pass its neighbours keeps its time.
        return lines.mapIndexed { i, line ->
            val fits = starts[i] >= (starts.getOrNull(i - 1) ?: 0) && starts[i] <= (starts.getOrNull(i + 1)?.takeIf { it >= 0 } ?: Long.MAX_VALUE)
            if (fits) line.copy(startTime = starts[i]) else line
        }
    }

    private fun key(audio: File, lines: List<Lyrics.Item>): String {
        val text = lines.joinToString("\n", "$VERSION\n${audio.absolutePath}\n${audio.length()}\n${audio.lastModified()}\n") { "${it.startTime} ${it.endTime} ${it.text}" }
        return MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** One row per line, with the letters, the start and the end of each word. */
    private fun write(file: File, words: List<List<Lyrics.Item>>) {
        try {
            AtomicFiles.write(file, words.joinToString("\n") { line -> line.joinToString(" ") { "${it.text.length},${it.startTime},${it.endTime}" } }.encodeToByteArray())
            folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MOST_KEPT).forEach { it.delete() }
        } catch (e: IOException) {
            log.warn("Cannot keep the times of the words: {}", e.message)
        }
    }

    private fun read(file: File, lines: List<Lyrics.Item>): List<List<Lyrics.Item>>? = runCatching {
        val rows = AtomicFiles.readOrNull(file)?.decodeToString()?.split('\n') ?: return null
        check(rows.size == lines.size)
        file.setLastModified(System.currentTimeMillis())
        rows.mapIndexed { i, row ->
            var at = 0
            if (row.isEmpty()) emptyList() else row.split(' ').map { word ->
                val (letters, start, end) = word.split(',').map { it.toLong() }
                Lyrics.Item(lines[i].text.substring(at, at + letters.toInt()), start, end).also { at += letters.toInt() }
            }
        }
    }.onFailure { file.delete() }.getOrNull()

    private companion object {
        /** To change with the models or the way words are placed: what was kept is then found again. */
        const val VERSION = 1
        const val RAW = "listening.pcm"
        const val LONGEST_MS = 15 * 60_000L
        const val MOST_KEPT = 5_000
    }
}
