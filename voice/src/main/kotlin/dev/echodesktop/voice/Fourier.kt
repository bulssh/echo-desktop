package dev.echodesktop.voice

import kotlin.math.cos
import kotlin.math.sin

/** Fourier transform of [size] complex numbers in place, [size] being a power of two. Not for several threads at once. */
internal class Fourier(private val size: Int) {
    private val cosines = FloatArray(size / 2) { cos(2 * Math.PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { sin(2 * Math.PI * it / size).toFloat() }
    private val swapped = IntArray(size) { Integer.reverse(it) ushr (32 - Integer.numberOfTrailingZeros(size)) }

    init { require(size > 1 && Integer.bitCount(size) == 1) }

    /** With [back], the inverse transform, not divided by [size]. */
    fun transform(re: FloatArray, im: FloatArray, back: Boolean = false) {
        for (i in 0 until size) {
            val j = swapped[i]
            if (j > i) {
                val r = re[i]; re[i] = re[j]; re[j] = r
                val m = im[i]; im[i] = im[j]; im[j] = m
            }
        }
        var half = 1
        while (half < size) {
            val step = size / (2 * half)
            var start = 0
            while (start < size) {
                for (k in 0 until half) {
                    val c = cosines[k * step]
                    val s = if (back) sines[k * step] else -sines[k * step]
                    val a = start + k
                    val b = a + half
                    val r = re[b] * c - im[b] * s
                    val m = re[b] * s + im[b] * c
                    re[b] = re[a] - r; im[b] = im[a] - m
                    re[a] += r; im[a] += m
                }
                start += 2 * half
            }
            half *= 2
        }
    }
}

/** Hann window of [size] samples, for frames that overlap. */
internal fun hann(size: Int) = FloatArray(size) { (0.5 - 0.5 * cos(2 * Math.PI * it / size)).toFloat() }
