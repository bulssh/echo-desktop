package dev.echodesktop.voice

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Listens to the voice of a song, on this computer and without any network. [models] holds the two models;
 * [prepare] comes before the library of the models is needed. They are loaded for one song and let go after it, since a song is only ever listened to once.
 */
class VoiceListener(private val models: File, private val littleMemory: Boolean = false, private val prepare: () -> Unit = {}) {
    val isAvailable: Boolean get() = File(models, VOICE).isFile && File(models, SOUNDS).isFile

    /** Starts to listen to [sound]. Slow: about one second of one processor core for twelve seconds of music. */
    fun listen(sound: StereoSound): Listening { prepare(); return Listening(sound) }

    inner class Listening internal constructor(sound: StereoSound) : AutoCloseable {
        private val environment = OrtEnvironment.getEnvironment().also { it.setTelemetry(false) }
        private val isolating = session(environment, VOICE)
        private val reading = try { session(environment, SOUNDS) } catch (e: OrtException) { isolating.close(); throw e }
        private val voice = VoiceIsolator(environment, isolating).Run(sound)
        private val part = if (littleMemory) SoundReader.SMALL_PART else SoundReader.PART
        private val reader = SoundReader(environment, reading, part)
        private var parts = 0
        private var done = 0
        private var isolated = 0L
        private var read = 0L

        /** Where the time went, for the log. */
        val times: String get() = "${voice.waited / 1_000_000} ms of waiting for the sound, ${(isolated - voice.waited) / 1_000_000} ms for the voice, ${read / 1_000_000} ms for its sounds"

        /**
         * The sounds that follow those already given, [Phonemes.CLASSES][dev.echodesktop.core.lyrics.voice.Phonemes.CLASSES]
         * scores for each [FRAME_MS]; null at the end of the song. The first ones come quickly, the others in larger parts, which cost less.
         */
        fun next(stopped: () -> Boolean = { false }): List<FloatArray>? {
            while (!stopped()) {
                val known = SoundReader.frames(voice.size)
                val ready = if (voice.isOver) known else known - SoundReader.MARGIN
                if (voice.isOver && done >= known) return null
                val enough = if (parts < QUICK_PARTS) 1 else part
                if (voice.isOver || ready - done >= enough) {
                    val end = minOf(ready, done + part)
                    val start = System.nanoTime()
                    return reader.read(voice.samples, voice.first, done, end, known).also {
                        read += System.nanoTime() - start
                        done = end
                        parts++
                        voice.forget(SoundReader.firstSample(end))
                    }
                }
                val start = System.nanoTime()
                voice.next()
                isolated += System.nanoTime() - start
            }
            return null
        }

        override fun close() {
            isolating.close()
            reading.close()
        }
    }

    private fun session(environment: OrtEnvironment, name: String): OrtSession = OrtSession.SessionOptions().use { options ->
        // The caller's thread alone, with its low priority: the music and the window come first.
        options.setIntraOpNumThreads(1)
        options.setInterOpNumThreads(1)
        options.setMemoryPatternOptimization(false)
        options.setCPUArenaAllocator(false)
        if (littleMemory) options.addConfigEntry("session.disable_prepacking", "1")
        environment.createSession(File(models, name).path, options)
    }

    companion object {
        const val VOICE = "vocals.int8.onnx"
        const val SOUNDS = "sounds.int8.onnx"
        const val RATE = VoiceIsolator.RATE
        const val FRAME_MS = SoundReader.FRAME_MS
        private const val QUICK_PARTS = 5
    }
}

/**
 * Raw sound in a file: two channels of 16-bit samples at 44.1 kHz, without a header. The file may still be
 * written while it is read, until [isWhole] says so.
 */
class RawSoundFile(private val file: File, private val stopped: () -> Boolean = { false }, private val isWhole: () -> Boolean = { true }) : StereoSound, AutoCloseable {
    private var input: RandomAccessFile? = null

    override fun await(samples: Int): Int {
        while (true) {
            // Asked first: what is written before the end is announced counts.
            val whole = isWhole()
            val length = (file.length() / BYTES).coerceAtMost(Int.MAX_VALUE / 4L).toInt()
            if (whole || length >= samples || stopped()) return length
            Thread.sleep(WAIT_MS)
        }
    }

    override fun read(at: Int, left: FloatArray, right: FloatArray) {
        left.fill(0f); right.fill(0f)
        val input = input ?: (if (file.isFile) RandomAccessFile(file, "r") else return).also { input = it }
        val length = (input.length() / BYTES).coerceAtMost(Int.MAX_VALUE / 4L).toInt()
        val from = at.coerceIn(0, length)
        val to = (at + left.size).coerceIn(from, length)
        val bytes = ByteArray((to - from) * BYTES)
        input.seek(from.toLong() * BYTES)
        input.readFully(bytes)
        val samples = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        for (i in 0 until to - from) { left[from - at + i] = samples[2 * i] / 32768f; right[from - at + i] = samples[2 * i + 1] / 32768f }
    }

    override fun close() { input?.close() }

    private companion object {
        const val BYTES = 4
        const val WAIT_MS = 50L
    }
}
