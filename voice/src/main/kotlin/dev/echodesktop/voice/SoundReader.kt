package dev.echodesktop.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import dev.echodesktop.core.lyrics.voice.Phonemes
import java.nio.FloatBuffer
import kotlin.math.log10
import kotlin.math.pow

/** Tells which sounds of speech are sung at each moment (model of J. Huang, E. Benetos and S. Ewert, MIT licence). */
internal class SoundReader(private val environment: OrtEnvironment, private val model: OrtSession, part: Int) {
    private val fourier = Fourier(WINDOW)
    private val hann = hann(WINDOW)
    private val bands = bands()
    private val powers = nativeFloats(BANDS * (part + 2 * MARGIN) * STEP)

    /**
     * One row of [Phonemes.CLASSES] scores per [FRAME_MS] of [voice], in one channel at 22.05 kHz from the sample [origin] on, for the frames
     * [first] until [end]. A sound is told by those around it: [MARGIN] frames more on each side, among the [known] ones.
     */
    fun read(voice: FloatArray, origin: Int, first: Int, end: Int, known: Int): List<FloatArray> {
        val from = (first - MARGIN).coerceAtLeast(0)
        val to = (end + MARGIN).coerceAtMost(known)
        val scores = OnnxTensor.createTensor(environment, spectrogram(voice, origin, from * STEP, (to - from) * STEP), longArrayOf(1, 1, BANDS.toLong(), ((to - from) * STEP).toLong())).use { input ->
            model.run(mapOf("mel" to input)).use { (it[0] as OnnxTensor).floatBuffer }
        }
        return (first until end).map { t -> FloatArray(Phonemes.CLASSES) { scores.get((t - from) * Phonemes.CLASSES + it) } }
    }

    /** Power in each band, one band after the other. */
    private fun spectrogram(voice: FloatArray, origin: Int, first: Int, count: Int): FloatBuffer {
        val out = powers.clear().limit(BANDS * count)
        val re = FloatArray(WINDOW)
        val im = FloatArray(WINDOW)
        for (f in 0 until count) {
            val start = (first + f) * HOP - WINDOW / 2 - origin
            for (i in 0 until WINDOW) { re[i] = voice.getOrElse(start + i) { 0f } * hann[i]; im[i] = 0f }
            fourier.transform(re, im)
            for ((b, band) in bands.withIndex()) {
                var sum = 0f
                for (k in band.weights.indices) { val at = band.first + k; sum += band.weights[k] * (re[at] * re[at] + im[at] * im[at]) }
                out.put(b * count + f, sum)
            }
        }
        return out
    }

    private class Band(val first: Int, val weights: FloatArray)

    /** Triangles spread as the ear hears (mel scale). */
    private fun bands(): List<Band> {
        val top = 2595 * log10(1 + RATE / 2.0 / 700)
        val edges = DoubleArray(BANDS + 2) { 700 * (10.0.pow(top * it / (BANDS + 1) / 2595) - 1) }
        return (0 until BANDS).map { b ->
            val weights = FloatArray(WINDOW / 2 + 1) { k ->
                val hz = k * RATE.toDouble() / WINDOW
                minOf((hz - edges[b]) / (edges[b + 1] - edges[b]), (edges[b + 2] - hz) / (edges[b + 2] - edges[b + 1])).coerceAtLeast(0.0).toFloat()
            }
            val first = weights.indexOfFirst { it > 0 }
            if (first < 0) Band(0, FloatArray(0)) else Band(first, weights.copyOfRange(first, weights.indexOfLast { it > 0 } + 1))
        }
    }

    companion object {
        private const val RATE = 22_050
        private const val WINDOW = 512
        private const val HOP = 256
        private const val BANDS = 128

        /** Columns of the spectrogram for one row of scores. */
        private const val STEP = 3
        const val FRAME_MS = 1000.0 * HOP * STEP / RATE

        /** About 21 s at a time, with [MARGIN], 3 s, more on each side. */
        const val PART = 600

        /** Half the memory of a longer part, for a little more work. */
        const val SMALL_PART = 240
        const val MARGIN = 90

        /** First sample that the frames from [frame] on need. */
        fun firstSample(frame: Int) = (frame - MARGIN) * STEP * HOP - WINDOW / 2

        /** Frames in this number of samples. */
        fun frames(samples: Int) = samples / HOP / STEP
    }
}
