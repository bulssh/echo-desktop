package dev.echodesktop.app.ui.m3

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A wave: its outline and the width of its line. Lengths are parts of half the size of the logo. */
internal class FlowerWave(val shape: RoundShape, val width: Float)

/** How the logo stands at one moment. [opening] goes from a round point (0) to the flower (1). */
internal class FlowerPose(
    val waves: List<FlowerWave> = emptyList(), val radius: Float = 0f, val opening: Float = 0f, val degrees: Float = 0f, val sign: Float = 0f,
) {
    companion object {
        const val FULL = 0.94f
        val Rest = FlowerPose(radius = FULL, opening = 1f, sign = 1f)

        /** Before the launch: nothing yet. */
        val Hidden = FlowerPose()
    }
}

/** Sideways move and tilt under the pointer. */
internal class FlowerShake(val shift: Float, val degrees: Float) {
    companion object {
        val None = FlowerShake(0f, 0f)
    }
}

/**
 * Moves of the logo, as functions of the seconds since they began. The point bursts into two waves,
 * which bounce on an edge that is never drawn, the outline of the flower, and come back as a point:
 * it opens into the flower.
 */
internal object FlowerMotion {
    const val LAUNCH_S = 3f
    const val CLICK_S = 2.84f
    const val SHAKE_S = 0.75f

    private const val EDGE = 0.88f
    private const val POINT = 0.2f
    private const val WAVE = 0.11f
    private const val BURST = 0.4f
    private const val BOUNCE = 1.2f
    private const val BACK = 1.85f
    private const val BORN = 1.78f
    private const val OPENS = 1.98f
    private const val SIGN = 2.2f
    private const val CLOSING = 0.24f
    private const val OPENING_TURN = -52f

    /** Start of each wave, and when it reaches the edge. */
    private val out = listOf(BURST to 1f, 0.62f to 1.15f)

    fun launch(t: Float): FlowerPose = when {
        t < BURST -> FlowerPose(radius = POINT * spring(t, 0.6f, 900f) * (1 - 0.25f * smooth((t - 0.2f) / 0.2f)))
        t < BOUNCE -> FlowerPose(waves = out.filter { t >= it.first }.map { (from, to) ->
            val r = (1 - (1 - part((t - from) / (to - from))).pow(2.2f)) * EDGE
            FlowerWave(Shapes3.Flower.within(r, EDGE), min(r * 1.2f, WAVE))
        })
        else -> {
            val waves = if (t >= BACK) emptyList() else {
                val q = ((t - BOUNCE) / (BACK - BOUNCE)).pow(1.8f)
                listOf(FlowerWave(Shapes3.Flower.within(1f, EDGE * (1 - q)), mix(WAVE, POINT, q)))
            }
            val open = spring(t - OPENS, 0.62f, 230f)
            FlowerPose(waves, mix(POINT * spring(t - BORN, 0.55f, 420f), FlowerPose.FULL, open), part(open), (1 - open) * OPENING_TURN, spring(t - SIGN, 0.55f, 320f))
        }
    }

    /** The flower closes into the point, then the same as at the launch. */
    fun click(t: Float): FlowerPose {
        if (t >= CLOSING) return launch(t - CLOSING + BURST)
        val q = smooth(t / CLOSING)
        return FlowerPose(radius = mix(FlowerPose.FULL, 0.15f, q), opening = 1 - q, degrees = q * 28f, sign = 1 - part(q * 1.6f))
    }

    /** Right and left three times, less and less. */
    fun shake(t: Float): FlowerShake {
        if (t <= 0f || t >= SHAKE_S) return FlowerShake.None
        val k = (1 - t / SHAKE_S).pow(1.4f) * sin(t / SHAKE_S * 6 * PI.toFloat())
        return FlowerShake(k * 0.09f, k * 13f)
    }

    private fun part(x: Float) = x.coerceIn(0f, 1f)
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun smooth(x: Float) = part(x).let { it * it * (3 - 2 * it) }

    /** From 0 to 1 like a spring let go at 0, which goes a little past 1. */
    private fun spring(t: Float, damping: Float, stiffness: Float): Float {
        if (t <= 0f) return 0f
        val w = sqrt(stiffness)
        val d = w * sqrt(1 - damping * damping)
        return 1 - exp(-damping * w * t) * (cos(d * t) + damping * w / d * sin(d * t))
    }
}
