package dev.echodesktop.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.core.lyrics.voice.LyricsFollower
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Places the words of a song by listening to it, and its lines too when the lyrics have no time. Done once for a song and
 * its text, then kept in [folder]. One song at a time, on a thread that gives way to everything else.
 */
class HeardWords(
    private val folder: File,
    private val listener: VoiceListener,
    /** What is being listened to waits, and goes on from there. */
    private val isPaused: () -> Boolean = { false },
    /** Writes the sound of a file, or of a stream, as [RawSoundFile] reads it; false when it cannot. */
    private val decode: (source: String, target: File, stopped: () -> Boolean) -> Boolean,
) {
    /** A song to listen to: [source] is a file or an address, and [id] names it for good. */
    class Song(val id: String, val source: String, val name: String) {
        companion object {
            fun of(audio: File) = Song("${audio.absolutePath}\n${audio.length()}\n${audio.lastModified()}", audio.absolutePath, audio.name)
        }
    }

    private val log = LoggerFactory.getLogger(HeardWords::class.java)
    private val dispatcher: CoroutineDispatcher by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "voice-listener").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }.asCoroutineDispatcher()
    }

    /** Whether something was found, or not, when this song was listened to. */
    fun isKept(song: Song, lyrics: FoundLyrics): Boolean = File(folder, key(song, lyrics.lines)).isFile

    /**
     * [lyrics] with their words at the times heard, again and again while the [song] is listened to: the first ones come
     * within seconds. Nothing when they cannot be found. With [onlyKept], a song that was not listened to yet stays so.
     */
    fun follow(song: Song, lyrics: FoundLyrics, durationMs: Long?, onlyKept: Boolean = false): Flow<FoundLyrics> {
        if (durationMs == null || durationMs !in 1..LONGEST_MS) return emptyFlow()
        return flow {
            val kept = File(folder, key(song, lyrics.lines))
            val known = read(kept, lyrics.lines)
            when {
                known != null -> emit(known.onto(lyrics))
                kept.isFile || onlyKept || !listener.isAvailable -> Unit
                else -> try {
                    listen(song, lyrics, durationMs, kept)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.warn("Cannot listen to {}", song.name, e)
                } catch (e: LinkageError) {
                    // The library of the models, missing or refused by Windows.
                    log.warn("Cannot listen to songs on this computer: {}", e.toString())
                }
            }
        }.conflate().flowOn(dispatcher)
    }

    private suspend fun FlowCollector<FoundLyrics>.listen(song: Song, lyrics: FoundLyrics, durationMs: Long, kept: File) {
        val follower = LyricsFollower.of(lyrics.lines, VoiceListener.FRAME_MS) ?: return
        val job = currentCoroutineContext().job
        val start = System.nanoTime()
        fun elapsed() = (System.nanoTime() - start) / 1_000_000
        folder.mkdirs()
        val raw = File(folder, RAW)
        raw.delete()
        var over = false
        // Written on another thread, read here as it grows.
        val decoder = Decoder(song.source, raw) { isOverAfterPause { over || !job.isActive } }
        var first = -1L
        var heardMs = 0.0
        var times = ""
        var told = TELL_EVERY_MS
        var last: LyricsFollower.Heard? = null
        try {
            RawSoundFile(raw, stopped = { !job.isActive }, isWhole = { decoder.isOver }).use { sound ->
                listener.listen(sound).use { listening ->
                    while (true) {
                        val sounds = listening.next { isOverAfterPause { !job.isActive } } ?: break
                        follower.add(sounds)
                        heardMs += sounds.size * VoiceListener.FRAME_MS
                        times = listening.times
                        if (heardMs >= told) {
                            log.info("Listened to {} s of {} in {} ms: {}", (heardMs / 1000).toInt(), song.name, elapsed(), times)
                            told += TELL_EVERY_MS
                        }
                        val heard = follower.heard(ended = false) ?: continue
                        if (first < 0) first = elapsed()
                        last = heard
                        emit(heard.onto(lyrics))
                    }
                }
            }
            job.ensureRunning()
            // A song cut short says nothing of its end: what was found stays on screen, and nothing is kept.
            if (!decoder.isComplete || heardMs < durationMs * MOST_OF_IT) { log.info("{} could not be read to its end: nothing kept ({})", song.name, times); return }
            val end = follower.heard(ended = true)
            log.info(
                "Words heard in {}: {} of {} sung lines ({} in all), the first ones after {} ms, all after {} ms ({}, decoded in {} ms)", song.name,
                end?.words?.count { it.isNotEmpty() } ?: 0, follower.sungLines, lyrics.lines.size, first, elapsed(), times, decoder.tookMs,
            )
            write(kept, end)
            if (end != null) emit(end.onto(lyrics)) else if (last != null) emit(lyrics)
        } finally {
            over = true
            decoder.join()
            raw.delete()
        }
    }

    private inline fun isOverAfterPause(isOver: () -> Boolean): Boolean {
        while (isPaused() && !isOver()) Thread.sleep(PAUSE_CHECK_MS)
        return isOver()
    }

    private fun kotlinx.coroutines.Job.ensureRunning() { if (!isActive) throw CancellationException("Another song") }

    private inner class Decoder(source: String, target: File, stopped: () -> Boolean) {
        @Volatile var isComplete = false
            private set
        @Volatile var tookMs = 0L
            private set
        private val thread = thread(name = "voice-decoder", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            val start = System.nanoTime()
            isComplete = try { decode(source, target, stopped) } catch (e: Exception) { log.warn("Cannot decode a song: {}", e.toString()); false }
            tookMs = (System.nanoTime() - start) / 1_000_000
        }
        val isOver: Boolean get() = !thread.isAlive
        fun join() = thread.join()
    }

    /** The lines start with their first word: the source may have them a little early or late. */
    private fun LyricsFollower.Heard.onto(lyrics: FoundLyrics): FoundLyrics {
        val starts = lines.mapIndexed { i, line -> words[i].firstOrNull()?.startTime ?: line.startTime }
        // Never out of order: a line that would pass its neighbours keeps its time.
        val moved = lines.mapIndexed { i, line ->
            val fits = starts[i] >= (starts.getOrNull(i - 1) ?: 0) && starts[i] <= (starts.getOrNull(i + 1)?.takeIf { it >= 0 } ?: Long.MAX_VALUE)
            if (fits) line.copy(startTime = starts[i]) else line
        }
        return lyrics.copy(lines = moved, words = words)
    }

    private fun key(song: Song, lines: List<Lyrics.Item>): String {
        val text = lines.joinToString("\n", "$VERSION\n${song.id}\n") { "${it.startTime} ${it.endTime} ${it.text}" }
        return MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** One row per line: its start and its end, then the letters, the start and the end of each word. A single "-" when nothing was found. */
    private fun write(file: File, heard: LyricsFollower.Heard?) {
        try {
            val text = heard?.lines?.mapIndexed { i, line ->
                (listOf("${line.startTime},${line.endTime}") + heard.words[i].map { "${it.text.length},${it.startTime},${it.endTime}" }).joinToString(" ")
            }?.joinToString("\n") ?: NOTHING
            AtomicFiles.write(file, text.encodeToByteArray())
            folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MOST_KEPT).forEach { it.delete() }
        } catch (e: IOException) {
            log.warn("Cannot keep the times of the words: {}", e.message)
        }
    }

    private fun read(file: File, lines: List<Lyrics.Item>): LyricsFollower.Heard? = runCatching {
        val text = AtomicFiles.readOrNull(file)?.decodeToString() ?: return null
        file.setLastModified(System.currentTimeMillis())
        if (text == NOTHING) return null
        val rows = text.split('\n').map { row -> row.split(' ').map { part -> part.split(',').map { it.toLong() } } }
        check(rows.size == lines.size)
        LyricsFollower.Heard(
            rows.mapIndexed { i, row -> Lyrics.Item(lines[i].text, row[0][0], row[0][1]) },
            rows.mapIndexed { i, row ->
                var at = 0
                row.drop(1).map { (letters, start, end) -> Lyrics.Item(lines[i].text.substring(at, at + letters.toInt()), start, end).also { at += letters.toInt() } }
            },
        )
    }.onFailure { file.delete() }.getOrNull()

    private companion object {
        /** To change with the models or the way words are placed: what was kept is then found again. */
        const val VERSION = 4
        const val TELL_EVERY_MS = 60_000.0
        const val PAUSE_CHECK_MS = 100L
        const val RAW = "listening.pcm"
        const val NOTHING = "-"
        const val LONGEST_MS = 15 * 60_000L
        const val MOST_OF_IT = 0.9
        const val MOST_KEPT = 5_000
    }
}
