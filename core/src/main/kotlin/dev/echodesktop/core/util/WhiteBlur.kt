package dev.echodesktop.core.util

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Maths for blurring white drawings (lyrics) on the CPU so that they match a Gaussian blur.
 * Three box passes of radius b have the variance b(b+1) of a Gaussian, so a Gaussian of
 * sigma s matches a box radius of (sqrt(4s²+1)-1)/2, which is usually not a whole number:
 * the look in between is a mix of the two nearest whole box radii.
 */
object WhiteBlur {
    /** Box radius (not a whole number) matching Skia's blur of [radiusPx], as used by Modifier.blur. */
    fun boxRadius(radiusPx: Float): Float {
        if (radiusPx <= 0f) return 0f
        val sigma = radiusPx * 0.57735f + 0.5f
        return (sqrt(4 * sigma * sigma + 1) - 1) / 2
    }

    /** The two whole box radii to mix for [box], and the weight of the larger one. */
    data class Mix(val low: Int, val high: Int, val highWeight: Float)

    fun mix(box: Float): Mix {
        val low = floor(box).toInt().coerceAtLeast(0)
        val weight = (box - low).coerceIn(0f, 1f)
        return Mix(low, low + 1, weight)
    }

    /** Transparent border needed around the drawing for a blur of box radius [box] to spread. */
    fun padFor(box: Int): Int = if (box <= 0) 0 else ceil(box * 3f).toInt() + 2

    /** [pixels] ([width] x [height]) with its transparent border changed from [pad] to [newPad] on every side. */
    fun repad(pixels: IntArray, width: Int, height: Int, pad: Int, newPad: Int): IntArray {
        if (pad == newPad) return pixels
        val innerW = width - 2 * pad
        val innerH = height - 2 * pad
        require(innerW >= 0 && innerH >= 0) { "pad $pad too large for ${width}x$height" }
        val w = innerW + 2 * newPad
        val h = innerH + 2 * newPad
        val out = IntArray(w * h)
        // Keep the drawing; when the border shrinks, whatever lay in the removed border is dropped.
        val shift = newPad - pad
        for (y in 0 until height) {
            val ty = y + shift
            if (ty < 0 || ty >= h) continue
            for (x in 0 until width) {
                val tx = x + shift
                if (tx < 0 || tx >= w) continue
                out[ty * w + tx] = pixels[y * width + x]
            }
        }
        return out
    }

    /** White everywhere, only alpha differs: blurring then has no dark fringe from transparent (black) pixels. */
    fun whiten(pixels: IntArray): IntArray = IntArray(pixels.size) { pixels[it] or 0x00FFFFFF }
}
