package dev.echodesktop.core.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WhiteBlurTest {
    @Test
    fun boxRadiusMatchesGaussianVariance() {
        val b = WhiteBlur.boxRadius(6f)
        val sigma = 6f * 0.57735f + 0.5f
        assertEquals(sigma * sigma, b * (b + 1), 1e-3f)
        assertEquals(0f, WhiteBlur.boxRadius(0f))
    }

    @Test
    fun mixUsesTwoNearestRadii() {
        val m = WhiteBlur.mix(1.25f)
        assertEquals(1, m.low)
        assertEquals(2, m.high)
        assertEquals(0.25f, m.highWeight, 1e-6f)
        assertEquals(WhiteBlur.Mix(2, 3, 0f), WhiteBlur.mix(2f))
    }

    @Test
    fun repadKeepsTheDrawingCentred() {
        // 1x1 drawing with a border of 1 -> 3x3.
        val src = IntArray(9).also { it[4] = 7 }
        val grown = WhiteBlur.repad(src, 3, 3, 1, 2)
        assertEquals(25, grown.size)
        assertEquals(7, grown[2 * 5 + 2])
        assertEquals(1, grown.count { it != 0 })
        val shrunk = WhiteBlur.repad(grown, 5, 5, 2, 0)
        assertEquals(listOf(7), shrunk.toList())
    }

    @Test
    fun whitenKeepsAlpha() {
        val out = WhiteBlur.whiten(intArrayOf(0x80000000.toInt(), 0))
        assertEquals(0x80FFFFFF.toInt(), out[0])
        assertEquals(0x00FFFFFF, out[1])
        assertTrue(WhiteBlur.padFor(0) == 0 && WhiteBlur.padFor(2) == 8)
    }
}
