package dev.echodesktop.app

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The frosted glass of the start-up picture, computed on a picture of the screen shrunk to [SIDE] pixels:
 * Java has just started and is slow, Windows does the rest.
 */
internal object SplashGlass {
    const val SIDE = 48

    /** Reach of the average, in pixels of the small picture: three in a row are close to a Gaussian blur. */
    private const val REACH = 2
    private const val PASSES = 3

    /** Half of the square around the point that the launcher already shows in the middle. */
    private const val POINT = 3
    private const val TINT = 0x10151C
    private const val TINT_DARK = 0.3f
    private const val TINT_LIGHT = 0.76f

    /** The 0xRRGGBB pixels [behind] the glass, blurred and tinted, opaque. */
    fun frost(behind: IntArray): IntArray {
        val clean = behind.copyOf()
        hidePoint(clean)
        val channels = List(3) { channel ->
            var plane = FloatArray(clean.size) { (clean[it] shr (16 - 8 * channel) and 0xFF).toFloat() }
            repeat(2 * PASSES) { plane = averagedAndTurned(plane) }
            plane
        }
        val (red, green, blue) = channels
        // Darkened, more so over a light screen: the blue flower must stand out over any of them. Light as
        // the eye measures it (WCAG luminance, with a square for the curve of the screen).
        fun square(value: Float) = value * value / (255f * 255f)
        var light = 0f
        for (i in clean.indices) light += 0.2126f * square(red[i]) + 0.7152f * square(green[i]) + 0.0722f * square(blue[i])
        val strength = TINT_DARK + (TINT_LIGHT - TINT_DARK) * sqrt(light / clean.size)
        return IntArray(clean.size) { i ->
            channels.foldIndexed(0xFF) { channel, pixel, plane ->
                val tint = TINT shr (16 - 8 * channel) and 0xFF
                (pixel shl 8) or (plane[i] + (tint - plane[i]) * strength).roundToInt().coerceIn(0, 255)
            }
        }
    }

    /** What is on both sides of the point takes its place. */
    private fun hidePoint(pixels: IntArray) {
        val from = SIDE / 2 - POINT - 1
        val to = SIDE / 2 + POINT
        for (y in from..to) {
            for (x in from..to) pixels[y * SIDE + x] = pixels[y * SIDE + if (x < SIDE / 2) from - 1 else to + 1]
        }
    }

    /** Each line averaged, with lines and columns swapped: twice for both directions. */
    private fun averagedAndTurned(from: FloatArray): FloatArray {
        val out = FloatArray(from.size)
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            var sum = 0f
            for (d in -REACH..REACH) sum += from[y * SIDE + (x + d).coerceIn(0, SIDE - 1)]
            out[x * SIDE + y] = sum / (2 * REACH + 1)
        }
        return out
    }
}
