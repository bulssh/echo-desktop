package dev.echodesktop.core.util

/**
 * Separable box blur on ARGB pixels; three passes approximate a Gaussian. Meant for tiny images
 * (a cover shrunk to ~64 px) that are then drawn stretched: a blurred backdrop costs one cheap
 * bitmap draw per frame instead of a full-window blur filter.
 */
object BoxBlur {
    fun blur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3): IntArray {
        require(pixels.size == width * height) { "pixels do not match ${width}x$height" }
        if (radius <= 0 || width == 0 || height == 0) return pixels.copyOf()
        var src = pixels.copyOf()
        var dst = IntArray(src.size)
        repeat(passes) {
            pass(src, dst, width, height, radius, horizontal = true)
            pass(dst, src, width, height, radius, horizontal = false)
        }
        return src.also { dst = IntArray(0) }
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val window = 2 * r + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val c = i.coerceIn(0, length - 1)
                return if (horizontal) src[line * w + c] else src[c * w + line]
            }
            var a = 0; var red = 0; var g = 0; var b = 0
            for (i in -r..r) {
                val p = at(i)
                a += p ushr 24; red += p shr 16 and 0xFF; g += p shr 8 and 0xFF; b += p and 0xFF
            }
            for (i in 0 until length) {
                val out = (a / window shl 24) or (red / window shl 16) or (g / window shl 8) or (b / window)
                if (horizontal) dst[line * w + i] = out else dst[i * w + line] = out
                val add = at(i + r + 1)
                val remove = at(i - r)
                a += (add ushr 24) - (remove ushr 24)
                red += (add shr 16 and 0xFF) - (remove shr 16 and 0xFF)
                g += (add shr 8 and 0xFF) - (remove shr 8 and 0xFF)
                b += (add and 0xFF) - (remove and 0xFF)
            }
        }
    }
}
