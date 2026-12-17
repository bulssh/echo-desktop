package dev.echodesktop.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay

/** Level samples per second: enough for a fluid scroll, light on CPU (one mpv property read). */
private const val SAMPLE_MS = 33L

/**
 * Scrolling waveform of the output level: each bar is one 33 ms sample, mirrored around the
 * middle line, newest on the right. Bars are snapped to whole pixels so they stay crisp.
 * [level] returns 0..1 (null = unknown); sampling stops when [active] is false.
 */
@Composable
fun Waveform(level: () -> Float?, active: Boolean, color: Color, modifier: Modifier = Modifier, bars: Int = 72) {
    val samples = remember(bars) { FloatArray(bars) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, bars) {
        var smooth = 0f
        // Automatic gain: the bars use the range the track really covers (loud masters vary
        // over a few dB only), tracked slowly so quiet and loud passages still differ.
        var lo = 1f
        var hi = 0f
        while (true) {
            val raw = if (active) level() ?: 0f else 0f
            hi = kotlin.math.max(raw, hi - 0.0015f)
            lo = kotlin.math.min(raw, lo + 0.0015f)
            val span = kotlin.math.max(hi - lo, 0.06f)
            val target = if (active && raw > 0.01f) 0.12f + 0.88f * ((raw - lo) / span).coerceIn(0f, 1f) else 0f
            // Fast attack, slower release: peaks show at once and fall back smoothly.
            smooth = if (target > smooth) target else smooth * 0.6f + target * 0.4f
            System.arraycopy(samples, 1, samples, 0, bars - 1)
            samples[bars - 1] = smooth
            tick++
            if (!active && samples.all { it < 0.01f }) break
            delay(SAMPLE_MS)
        }
    }
    Canvas(modifier) {
        if (tick < 0) return@Canvas // Redraw on every new sample.
        val step = size.width / bars
        val barWidth = (step * 0.6f).coerceAtLeast(1f).let { kotlin.math.floor(it) }
        val mid = size.height / 2
        samples.forEachIndexed { i, v ->
            val h = kotlin.math.max(1f, kotlin.math.round(v * size.height / 2))
            val x = kotlin.math.floor(i * step + (step - barWidth) / 2)
            val alpha = 0.35f + 0.65f * (i + 1) / bars
            drawRoundRect(
                color.copy(alpha = alpha), Offset(x, mid - h), Size(barWidth, h * 2), CornerRadius(barWidth / 2, barWidth / 2),
            )
        }
    }
}
