package dev.echodesktop.app.ui.components

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class SliderKeysTest {
    private fun step(v: Float, r: ClosedFloatingPointRange<Float>, s: Float, m: SliderMove, snap: Boolean = true) =
        sliderStep(v, r, s, s * 5, m, snap)

    @Test
    fun arrowsMoveOneStepAndStayOnTheGrid() {
        var v = 0.7f
        repeat(3) { v = step(v, 0f..1f, 0.05f, SliderMove.Up) }
        assertEquals(85, (v * 100).let { kotlin.math.round(it).toInt() })
        assertEquals(1.05f, step(1f, 0.25f..3f, 0.05f, SliderMove.Up), 1e-4f)
        assertEquals(0.95f, step(1f, 0.25f..3f, 0.05f, SliderMove.Down), 1e-4f)
    }

    @Test
    fun clampsAtBothEnds() {
        assertEquals(1f, step(0.98f, 0f..1f, 0.05f, SliderMove.BigUp))
        assertEquals(-12f, step(-11f, -12f..12f, 1f, SliderMove.BigDown))
        assertEquals(0f, step(0f, 0f..12f, 1f, SliderMove.Down))
    }

    @Test
    fun homeAndEndJumpToTheEnds() {
        assertEquals(0.25f, step(1f, 0.25f..3f, 0.05f, SliderMove.Min))
        assertEquals(3f, step(1f, 0.25f..3f, 0.05f, SliderMove.Max))
    }

    @Test
    fun seekDoesNotSnap() {
        val fiveSeconds = 5_000f / 200_000f
        assertEquals(0.3333f + fiveSeconds, step(0.3333f, 0f..1f, fiveSeconds, SliderMove.Up, snap = false), 1e-5f)
    }

    @Test
    fun fractionalStartSnapsFromRangeStart() {
        // Speed 0.25…3 in 0.05 steps: 0.27 snaps to 0.30 after one press up.
        assertEquals(0.30f, step(0.27f, 0.25f..3f, 0.05f, SliderMove.Up), 1e-4f)
    }
}
