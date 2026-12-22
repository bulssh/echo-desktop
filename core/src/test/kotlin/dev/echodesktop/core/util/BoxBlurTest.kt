package dev.echodesktop.core.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoxBlurTest {
    @Test
    fun `uniform image stays the same`() {
        val px = IntArray(16 * 16) { 0xFF336699.toInt() }
        val out = BoxBlur.blur(px, 16, 16, 3)
        assertTrue(out.all { it == 0xFF336699.toInt() })
    }

    @Test
    fun `a single white pixel spreads and keeps full alpha`() {
        val px = IntArray(9 * 9) { 0xFF000000.toInt() }
        px[4 * 9 + 4] = 0xFFFFFFFF.toInt()
        val out = BoxBlur.blur(px, 9, 9, 1, passes = 1)
        val centre = out[4 * 9 + 4] and 0xFF
        val corner = out[0] and 0xFF
        assertTrue(centre in 1..254, "centre $centre")
        assertEquals(0, corner)
        assertTrue(out.all { it ushr 24 == 0xFF })
    }

    @Test
    fun `non square sizes are handled`() {
        val px = IntArray(7 * 3) { it * 1000 or (0xFF shl 24) }
        assertEquals(21, BoxBlur.blur(px, 7, 3, 2).size)
    }
}
