package dev.echodesktop.app.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CalmAnimationsTest {
    /** A screen that is always ready, whose time only moves with [skip] and one frame at a time. */
    private class Screen(private val frameMs: Long) : MonotonicFrameClock {
        var now = 0L
        var frames = 0
        fun skip(ms: Long) { now += ms }
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            now = (now / frameMs + 1) * frameMs
            frames++
            return onFrame(now * 1_000_000)
        }
    }

    private fun framesOfAnAnimation(frameMs: Long, calm: Boolean): Pair<Int, Float> = runBlocking {
        val screen = Screen(frameMs)
        val clock = if (calm) CalmClock(screen) { screen.skip(CalmAnimations.sleepFor(screen.now, CalmAnimations.FRAME_MS)) } else screen
        var last = 0f
        withContext(clock) { animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(700)) { value, _ -> last = value } }
        screen.frames to last
    }

    @Test
    fun `a fast screen draws far fewer frames, and the animation still ends`() {
        val (all, _) = framesOfAnAnimation(4, calm = false)
        val (calm, end) = framesOfAnAnimation(4, calm = true)
        assertTrue(calm * 2 <= all, "$calm frames instead of $all")
        assertEquals(1f, end)
    }

    @Test
    fun `no frame is lost at 60 Hz`() {
        assertEquals(framesOfAnAnimation(16, calm = false).first, framesOfAnAnimation(16, calm = true).first)
    }

    @Test
    fun `the wait is never one that the timer rounds up`() {
        for (now in 0L..100) for (period in listOf(12L, 24L, 33L)) CalmAnimations.sleepFor(now, period).let { assertTrue(it in 1..period && it % 10 != 0L) }
    }
}
