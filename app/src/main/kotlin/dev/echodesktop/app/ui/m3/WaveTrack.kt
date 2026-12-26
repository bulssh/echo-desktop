package dev.echodesktop.app.ui.m3

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.ui.components.nextBeat
import dev.echodesktop.app.ui.components.LocalUiActive
import kotlin.math.PI
import kotlin.math.sin

/** The wave of the played part: its [height] (0 flat, 1 full) and how far it has moved, in wave lengths. */
@Stable
class Wave internal constructor(internal val height: State<Float>, internal val shift: State<Float>)

/** A wave that moves while music plays, and flattens on pause. */
@Composable
fun rememberWave(playing: Boolean): Wave {
    val height = animateFloatAsState(if (playing) 1f else 0f, spring(1f, 380f))
    val shift = remember { mutableFloatStateOf(0f) }
    // Still in energy saver mode, and while nobody can see the window.
    val moving = playing && LocalUiActive.current && !dev.echodesktop.app.energy.EnergySaver.active
    LaunchedEffect(moving) {
        while (moving) {
            nextBeat()
            shift.floatValue = (System.nanoTime() / 1_000_000 % WAVE_PERIOD_MS) / WAVE_PERIOD_MS.toFloat()
        }
    }
    return remember(height, shift) { Wave(height, shift) }
}

private const val WAVE_PERIOD_MS = 1_600L
private val WAVE_LENGTH = 40.dp

/** Position in the track: a wave up to the handle, a line after it, a dot at the end. */
internal fun DrawScope.drawWaveTrack(value: Float, wave: Wave, fill: Color, rail: Color, enabled: Boolean, held: Boolean) {
    val line = 4.dp.toPx()
    val cy = size.height / 2
    val gap = 6.dp.toPx()
    val handle = (if (held) 2.dp else 4.dp).toPx()
    val x = handle / 2 + value * (size.width - handle)
    if (enabled) {
        val end = x - handle / 2 - gap
        drawWave(end, wave, fill)
        val tall = 20.dp.toPx()
        drawRoundRect(fill, Offset(x - handle / 2, cy - tall / 2), Size(handle, tall), CornerRadius(handle / 2))
    }
    val from = if (enabled) x + handle / 2 + gap else 0f
    if (from < size.width - line) {
        drawLine(rail, Offset(from + line / 2, cy), Offset(size.width - line / 2, cy), line, StrokeCap.Round)
        if (enabled) drawCircle(fill, line / 2, Offset(size.width - line / 2, cy))
    }
}

/** The wave from the start to [end], its ends rounded. */
private fun DrawScope.drawWave(end: Float, wave: Wave, fill: Color) {
    val line = 4.dp.toPx()
    if (end <= line) return
    val height = wave.height.value * 3.dp.toPx()
    val length = WAVE_LENGTH.toPx()
    val path = Path()
    var px = line / 2
    fun y(at: Float) = size.height / 2 + height * sin(2 * PI * (at / length - wave.shift.value)).toFloat()
    path.moveTo(px, y(px))
    val step = 3.dp.toPx()
    while (px < end - line / 2) {
        px = (px + step).coerceAtMost(end - line / 2)
        path.lineTo(px, y(px))
    }
    drawPath(path, fill, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A live stream has no position: the wave covers the whole width, without a handle. */
internal fun DrawScope.drawLiveWave(wave: Wave, fill: Color) = drawWave(size.width, wave, fill)

/** Any other setting: a thick track cut by its handle. */
internal fun DrawScope.drawThickTrack(value: Float, fill: Color, rail: Color, enabled: Boolean, held: Boolean) {
    val thick = 12.dp.toPx()
    val cy = size.height / 2
    val gap = 5.dp.toPx()
    val handle = (if (held) 2.dp else 4.dp).toPx()
    val x = handle / 2 + value * (size.width - handle)
    val outer = CornerRadius(thick / 2)
    val inner = CornerRadius(2.dp.toPx())
    fun part(from: Float, to: Float, start: CornerRadius, end: CornerRadius, color: Color) {
        if (to - from < 1f) return
        drawPath(Path().apply { addRoundRect(RoundRect(Rect(from, cy - thick / 2, to, cy + thick / 2), start, end, end, start)) }, color)
    }
    part(0f, x - handle / 2 - gap, outer, inner, fill)
    part(x + handle / 2 + gap, size.width, inner, outer, rail)
    if (enabled) {
        val tall = size.height.coerceAtMost(28.dp.toPx())
        drawRoundRect(fill, Offset(x - handle / 2, cy - tall / 2), Size(handle, tall), CornerRadius(handle / 2))
    }
}
