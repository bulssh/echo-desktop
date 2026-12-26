package dev.echodesktop.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.sqrt

/** Samples of a song, two channels at 44.1 kHz, between -1 and 1. */
interface StereoSound {
    /** Samples of one channel. */
    val length: Int

    /** Fills [left] and [right] from the sample [at]; silence before the start and after the end. */
    fun read(at: Int, left: FloatArray, right: FloatArray)
}

/**
 * Numbers handed to a model as they are, to be used again for each part of a song. From an ordinary buffer the
 * library makes a copy outside the Java heap at each call, which stays there until the next collection.
 */
internal fun nativeFloats(count: Int): FloatBuffer = ByteBuffer.allocateDirect(count * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()

/**
 * Keeps the voice of a song and drops the instruments: Spleeter (Deezer, MIT licence), which finds how much of
 * each frequency belongs to the voice. Works on 12 s at a time, so a long song takes no more memory than a short one.
 */
internal class VoiceIsolator(private val environment: OrtEnvironment, private val model: OrtSession) {
    private val fourier = Fourier(WINDOW)
    private val hann = hann(WINDOW)
    private val levels = nativeFloats(2 * BLOCK * BINS)

    /** The voice alone, in one channel at 22.05 kHz. */
    fun voice(sound: StereoSound, stopped: () -> Boolean): FloatArray? {
        val out = FloatArray((sound.length + 1) / 2)
        val frames = (sound.length + WINDOW - 1) / HOP + 1
        // What is ready to be written starts at the sample `block * BLOCK * HOP - WINDOW / 2`.
        val mixed = FloatArray(BLOCK * HOP + WINDOW)
        val halver = Halver(out)
        for (block in 0..(frames - 1) / BLOCK) {
            if (stopped()) return null
            addBlock(sound, block, mixed)
            halver.add(mixed, BLOCK * HOP, block * BLOCK * HOP - WINDOW / 2)
            mixed.copyInto(mixed, 0, BLOCK * HOP, mixed.size)
            mixed.fill(0f, WINDOW, mixed.size)
        }
        halver.finish()
        return out
    }

    private fun addBlock(sound: StereoSound, block: Int, mixed: FloatArray) {
        val left = FloatArray(BLOCK * HOP + WINDOW)
        val right = FloatArray(left.size)
        sound.read(block * BLOCK * HOP - WINDOW / 2, left, right)
        // Half of each spectrum is enough: the signal is real.
        val spectra = Array(4) { FloatArray(BLOCK * BINS) }
        val re = FloatArray(WINDOW)
        val im = FloatArray(WINDOW)
        for (f in 0 until BLOCK) {
            for (i in 0 until WINDOW) { re[i] = left[f * HOP + i] * hann[i]; im[i] = right[f * HOP + i] * hann[i] }
            // Both channels in one transform, told apart by their symmetry.
            fourier.transform(re, im)
            for (k in 0 until BINS) {
                val m = (WINDOW - k) % WINDOW
                val at = f * BINS + k
                val lr = (re[k] + re[m]) / 2; val li = (im[k] - im[m]) / 2
                val rr = (im[k] + im[m]) / 2; val ri = (re[m] - re[k]) / 2
                spectra[0][at] = lr; spectra[1][at] = li; spectra[2][at] = rr; spectra[3][at] = ri
                levels.put(at, sqrt(lr * lr + li * li)); levels.put(BLOCK * BINS + at, sqrt(rr * rr + ri * ri))
            }
        }
        val voice = FloatArray(2 * BLOCK * BINS)
        OnnxTensor.createTensor(environment, levels, longArrayOf(2, 1, BLOCK.toLong(), BINS.toLong())).use { input ->
            model.run(mapOf("x" to input)).use { (it[0] as OnnxTensor).floatBuffer.get(voice) }
        }
        for (f in 0 until BLOCK) {
            re.fill(0f); im.fill(0f)
            for (k in 0 until BINS) {
                val at = f * BINS + k
                val l = share(voice[at], levels[at])
                val r = share(voice[BLOCK * BINS + at], levels[BLOCK * BINS + at])
                re[k] = (spectra[0][at] * l + spectra[2][at] * r) / 2
                im[k] = (spectra[1][at] * l + spectra[3][at] * r) / 2
                if (k > 0) { re[WINDOW - k] = re[k]; im[WINDOW - k] = -im[k] }
            }
            fourier.transform(re, im, back = true)
            for (i in 0 until WINDOW) mixed[f * HOP + i] += re[i] * hann[i] / (WINDOW * OVERLAP_GAIN)
        }
    }

    private fun share(voice: Float, all: Float): Float = (voice / (all + 1e-6f)).coerceIn(0f, 1f).let { it * it }

    /** Drops one sample in two, after the frequencies that the rest cannot hold. */
    private class Halver(private val out: FloatArray) {
        private val filter = FloatArray(2 * REACH + 1) { i ->
            val x = (i - REACH) / 2.0
            val sinc = if (i == REACH) 1.0 else kotlin.math.sin(Math.PI * x) / (Math.PI * x)
            (sinc * (0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * i / (2 * REACH)))).toFloat()
        }.let { all -> val sum = all.sum(); FloatArray(all.size) { all[it] / sum } }

        /** The last samples of the block before, which the filter still needs. */
        private var kept = FloatArray(2 * REACH)
        private var next = 0

        /** [count] samples of [block], the first one being the sample [at] of the song. */
        fun add(block: FloatArray, count: Int, at: Int) {
            val all = FloatArray(kept.size + count)
            kept.copyInto(all)
            block.copyInto(all, kept.size, 0, count)
            val origin = at - kept.size
            while (next < out.size) {
                val centre = 2 * next - origin
                if (centre + REACH >= all.size) break
                var sum = 0f
                for (i in filter.indices) sum += filter[i] * all.getOrElse(centre - REACH + i) { 0f }
                out[next++] = sum
            }
            kept = all.copyOfRange(all.size - kept.size, all.size)
        }

        fun finish() = out.fill(0f, next.coerceAtMost(out.size), out.size)
    }

    companion object {
        const val RATE = 44_100
        private const val WINDOW = 4096
        private const val HOP = 1024
        private const val BLOCK = 512
        private const val BINS = 1024
        private const val REACH = 32

        /** Sum of the squares of the windows that cover one sample. */
        private const val OVERLAP_GAIN = 1.5f
    }
}
