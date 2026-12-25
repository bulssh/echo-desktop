package dev.echodesktop.voice

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import dev.echodesktop.core.lyrics.voice.HeardSounds
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Listens to the voice of a song, on this computer and without any network. [models] holds the two models;
 * they are loaded for one song and let go after it, since a song is only ever listened to once.
 */
class VoiceListener(private val models: File) {
    val isAvailable: Boolean get() = File(models, VOICE).isFile && File(models, SOUNDS).isFile

    /** Sounds sung in [sound]; null when [stopped] says so in the meantime. Slow: several seconds of one processor core. */
    fun listen(sound: StereoSound, stopped: () -> Boolean = { false }): HeardSounds? {
        val environment = OrtEnvironment.getEnvironment()
        val voice = session(environment, VOICE).use { VoiceIsolator(environment, it).voice(sound, stopped) } ?: return null
        val frames = session(environment, SOUNDS).use { SoundReader(environment, it).read(voice, stopped) } ?: return null
        return HeardSounds(frames, SoundReader.FRAME_MS)
    }

    private fun session(environment: OrtEnvironment, name: String): OrtSession = OrtSession.SessionOptions().use { options ->
        // The caller's thread alone, with its low priority: the music and the window come first.
        options.setIntraOpNumThreads(1)
        options.setInterOpNumThreads(1)
        options.setMemoryPatternOptimization(false)
        options.setCPUArenaAllocator(false)
        environment.createSession(File(models, name).path, options)
    }

    companion object {
        const val VOICE = "vocals.int8.onnx"
        const val SOUNDS = "sounds.int8.onnx"
        const val RATE = VoiceIsolator.RATE
    }
}

/** Raw sound in a file: two channels of 16-bit samples at 44.1 kHz, without a header. */
class RawSoundFile(file: File) : StereoSound, AutoCloseable {
    private val input = RandomAccessFile(file, "r")
    override val length: Int = (input.length() / BYTES).coerceAtMost(Int.MAX_VALUE / 4L).toInt()

    override fun read(at: Int, left: FloatArray, right: FloatArray) {
        left.fill(0f); right.fill(0f)
        val from = at.coerceIn(0, length)
        val to = (at + left.size).coerceIn(from, length)
        val bytes = ByteArray((to - from) * BYTES)
        input.seek(from.toLong() * BYTES)
        input.readFully(bytes)
        val samples = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        for (i in 0 until to - from) { left[from - at + i] = samples[2 * i] / 32768f; right[from - at + i] = samples[2 * i + 1] / 32768f }
    }

    override fun close() = input.close()

    private companion object { const val BYTES = 4 }
}
