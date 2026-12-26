package dev.echodesktop.app.ui.components

import androidx.compose.animation.VectorConverter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.State
import androidx.compose.runtime.monotonicFrameClock
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import dev.echodesktop.app.energy.EnergySaver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.GraphicsEnvironment

/**
 * Animations that come back all the time while music plays, such as the lyrics moving at each line. Every frame repaints
 * the whole window: at 240 Hz they cost four times what they do at 60 Hz, for a difference that the eye hardly sees.
 * On fast screens they get about 80 frames per second, all on the same ones; nothing changes on the others.
 */
internal object CalmAnimations {
    /** Shorter than a frame at 60 Hz, so that none is missed there. */
    const val FRAME_MS = 12L
    /** Up to this rate, an animation has every frame. */
    private const val FAST_HZ = 90
    private const val SCREENS_KNOWN_NS = 60_000_000_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var beat: Job? = null
    private var fast = false
    private var askedAt: Long? = null

    /** Runs [block], whose animations skip frames on a fast screen. */
    suspend fun <T> run(block: suspend () -> T): T {
        if (!onFastScreen()) return block()
        return withContext(CalmClock(currentCoroutineContext().monotonicFrameClock, ::nextBeat)) { block() }
    }

    @Synchronized
    private fun onFastScreen(): Boolean {
        val now = System.nanoTime()
        if (askedAt?.let { now - it < SCREENS_KNOWN_NS } != true) {
            askedAt = now
            fast = !GraphicsEnvironment.isHeadless() &&
                runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { it.displayMode.refreshRate > FAST_HZ } }.getOrDefault(false)
        }
        return fast
    }

    /** One wait shared by all: animations that woke up apart would each ask for a frame of their own. */
    private suspend fun nextBeat() {
        val shared = synchronized(this) {
            beat?.takeIf { it.isActive } ?: scope.launch { Thread.sleep(sleepFor(System.nanoTime() / 1_000_000, EnergySaver.frameMs(FRAME_MS))) }.also { beat = it }
        }
        shared.join()
    }

    /** Never a multiple of 10 ms, for which Java leaves Windows its coarse timer of 15.6 ms. */
    internal fun sleepFor(nowMs: Long, periodMs: Long): Long = untilBeat(nowMs, periodMs).let { if (it % 10 == 0L) it - 1 else it }
}

/** Gives a frame of [screen] only after [wait]. */
internal class CalmClock(private val screen: MonotonicFrameClock, private val wait: suspend () -> Unit) : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        wait()
        return screen.withFrameNanos(onFrame)
    }
}

/** `animateFloatAsState` as one of the [CalmAnimations]. */
@Composable
internal fun animateFloatCalmly(target: Float, spec: AnimationSpec<Float>): State<Float> {
    val value = remember { Animatable(target) }
    LaunchedEffect(target) { if (value.targetValue != target || value.value != target) CalmAnimations.run { value.animateTo(target, spec) } }
    return value.asState()
}

/** `animateColorAsState` as one of the [CalmAnimations]. */
@Composable
internal fun animateColorCalmly(target: Color, spec: AnimationSpec<Color>): State<Color> {
    val value = remember(target.colorSpace) { Animatable(target, Color.VectorConverter(target.colorSpace)) }
    LaunchedEffect(value, target) { if (value.targetValue != target || value.value != target) CalmAnimations.run { value.animateTo(target, spec) } }
    return value.asState()
}
