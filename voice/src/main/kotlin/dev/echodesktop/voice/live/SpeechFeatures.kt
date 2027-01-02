package dev.echodesktop.voice.live

import dev.echodesktop.voice.Fourier
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow

/**
 * How loud each of [BANDS] bands is, every 10 ms, as the speech models were taught it (Kaldi: windows of 25 ms,
 * from 20 Hz to 400 Hz below the top). One channel at 16 kHz, added as it comes.
 */
internal class SpeechFeatures {
    private val fourier = Fourier(SIZE)
    private val window = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * it / (WINDOW - 1))).pow(0.85).toFloat() }
    private val bands = bands()
    private var samples = FloatArray(WINDOW * 8)
    /** Samples kept, and the number of the first one; the first window starts before the sound, which is mirrored there. */
    private var count = 0
    private var first = -BEFORE
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private var started = false

    /** Calls [onFrame] for each new row of bands: the array is used again. */
    fun add(sound: FloatArray, onFrame: (FloatArray) -> Unit) {
        if (count + sound.size + BEFORE > samples.size) samples = samples.copyOf((count + sound.size + BEFORE) * 2)
        if (!started) {
            // Mirrored: the sample -1 is the sample 0.
            for (i in 0 until BEFORE) samples[i] = sound.getOrElse(BEFORE - 1 - i) { 0f }
            count = BEFORE
            started = true
        }
        sound.copyInto(samples, count)
        count += sound.size
        var at = 0
        while (at + WINDOW <= count) { onFrame(row(at)); at += HOP }
        samples.copyInto(samples, 0, at, count)
        count -= at
        first += at
    }

    private val row = FloatArray(BANDS)

    private fun row(at: Int): FloatArray {
        var mean = 0f
        for (i in 0 until WINDOW) mean += samples[at + i]
        mean /= WINDOW
        for (i in 0 until WINDOW) re[i] = samples[at + i] - mean
        for (i in WINDOW - 1 downTo 1) re[i] -= 0.97f * re[i - 1]
        re[0] -= 0.97f * re[0]
        for (i in 0 until WINDOW) re[i] *= window[i]
        re.fill(0f, WINDOW, SIZE)
        im.fill(0f)
        fourier.transform(re, im)
        for ((b, band) in bands.withIndex()) {
            var sum = 0f
            for (k in band.second.indices) { val i = band.first + k; sum += band.second[k] * (re[i] * re[i] + im[i] * im[i]) }
            row[b] = ln(maxOf(sum, Math.ulp(1f)))
        }
        return row
    }

    /** Triangles spread as the ear hears, with the slopes even on that scale. */
    private fun bands(): List<Pair<Int, FloatArray>> {
        fun mel(hz: Double) = 1127 * ln(1 + hz / 700)
        val low = mel(20.0)
        val step = (mel(RATE / 2 - 400.0) - low) / (BANDS + 1)
        return (0 until BANDS).map { b ->
            val left = low + b * step
            val all = FloatArray(SIZE / 2) { k ->
                val m = mel(k * RATE.toDouble() / SIZE)
                minOf((m - left) / step, (left + 2 * step - m) / step).coerceAtLeast(0.0).toFloat()
            }
            val from = all.indexOfFirst { it > 0 }.coerceAtLeast(0)
            from to all.copyOfRange(from, all.indexOfLast { it > 0 } + 1)
        }
    }

    companion object {
        const val RATE = 16_000
        const val BANDS = 80
        const val FRAME_MS = 10
        private const val WINDOW = 400
        private const val HOP = 160
        private const val SIZE = 512
        private const val BEFORE = (WINDOW - HOP) / 2
    }
}
