package dev.echodesktop.voice.live

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import dev.echodesktop.core.playback.LivePiece
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.slf4j.LoggerFactory
import java.io.File

/** What is known of the last lines said on a station, oldest first. [untilMs] is how far its sound was listened to. */
data class Captions(val lines: List<Caption> = emptyList(), val untilMs: Long = 0)

/** Subtitles of a station, made on this computer: nothing of what is heard leaves it. */
class LiveCaptions(private val prepare: () -> Unit = {}) {
    private val log = LoggerFactory.getLogger(LiveCaptions::class.java)

    /**
     * Writes what is said in [sound] with the speech model of the folder [speech], and translates it with each of [translations]
     * in turn (through English when two languages have no model of their own). The models stay in memory as long as this is collected.
     */
    fun follow(sound: Flow<LivePiece>, speech: File, translations: List<File> = emptyList()): Flow<Captions> = flow {
        prepare()
        val environment = OrtEnvironment.getEnvironment().also { it.setTelemetry(false) }
        val translators = ArrayList<Translator>()
        var run: Run? = null
        try {
            translations.forEach { translators += Translator(it, environment) }
            var heard = 0L
            var spent = 0L
            sound.collect { piece ->
                val start = System.nanoTime()
                // Another connection, or a piece that was missed: nothing holds together any more.
                var now = run
                if (now == null || now.connection != piece.connection || kotlin.math.abs(piece.atMs - now.endMs) > GAP_MS) {
                    run = null
                    val lines = now?.lines.orEmpty().takeIf { now?.connection == piece.connection }.orEmpty()
                    now?.close()
                    now = Run(SpeechReader(speech, environment), piece, lines, translators).also { run = it }
                }
                val captions = now.add(piece)
                spent += System.nanoTime() - start
                heard += piece.samples.size
                if (captions != null) emit(captions)
                if (heard >= REPORT) { log.info("Subtitles: {} % of one core for the last minutes", spent / 10_000 / (heard / 16)); heard = 0; spent = 0 }
            }
        } catch (e: OrtException) {
            log.warn("Subtitles are not possible: {}", e.message)
        } finally {
            run?.close()
            translators.forEach { it.close() }
        }
    }.flowOn(Dispatchers.Default)

    private class Run(private val reader: SpeechReader, first: LivePiece, var lines: List<Caption>, private val translators: List<Translator>) : AutoCloseable {
        val connection = first.connection
        private val startMs = first.atMs
        private val cut = CaptionLines(lines.lastOrNull()?.let { it.id + 1 } ?: 0)
        var endMs = first.atMs
            private set

        /** Null when nothing more was understood. */
        fun add(piece: LivePiece): Captions? {
            endMs = piece.endMs
            if (!reader.add(piece.samples)) return null
            fun List<SpokenPiece>.placed() = map { SpokenPiece(it.text, it.atMs + startMs, it.sure) }
            val until = endMs - reader.waitingMs
            val certain = reader.take().placed()
            val new = cut.add(certain, reader.maybe().placed(), until).map { line -> line.copy(translation = translated(line.text)) }
            lines = (lines.filter { it.isWhole && new.none { n -> n.id == it.id } } + new).takeLast(KEPT)
            return Captions(lines, until.toLong())
        }

        private fun translated(text: String) = if (translators.isEmpty()) null else translators.fold(text) { now, translator -> translator.translate(now) }

        override fun close() = reader.close()
    }

    private companion object {
        const val GAP_MS = 50.0
        const val KEPT = 200
        const val REPORT = 16_000L * 300
    }
}
