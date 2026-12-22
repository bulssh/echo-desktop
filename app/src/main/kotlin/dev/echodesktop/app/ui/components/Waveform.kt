package dev.echodesktop.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.core.settings.KeyValueStore
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin

/** Level samples per second: enough for a fluid scroll, light on CPU (one mpv property read). */

/** Shape of the visualizer. */
enum class WaveStyle(val label: String) {
    Bars("Bars"),
    Mirror("Mirror"),
    Ribbon("Ribbon"),
    Neon("Neon line"),
    Particles("Particles"),
    Led("LED meter"),
    Helix("Helix"),
    Needles("Needles"),
    Scope("Oscilloscope"),
    Equalizer("Equalizer bars"),
    Flames("Flames"),
    Hills("Hills"),
    Layers("Layered waves"),
    Strings("Strings"),
    GlowBars("Glow bars"),
    Spikes("Spikes"),
    Dust("Stardust"),
    Comb("Comb"),
}

/** Where the visualizer takes its colours from. */
enum class WaveColors(val label: String, val stops: List<Color> = emptyList()) {
    Accent("Accent color"),
    Cover("Cover color"),
    Fixed("Fixed color"),
    Energy("Sound energy"),
    Rainbow("Rainbow"),
    Aurora("Aurora", listOf(Color(0xFF00E5A8), Color(0xFF00B3FF), Color(0xFF8E5CFF))),
    Sunset("Sunset", listOf(Color(0xFFFFC44D), Color(0xFFFF6B5A), Color(0xFFE0379B))),
    Synthwave("Synthwave", listOf(Color(0xFF00F0FF), Color(0xFFB03CFF), Color(0xFFFF2E97))),
    Fire("Fire", listOf(Color(0xFFFFE36E), Color(0xFFFF8A00), Color(0xFFE4002B))),
    Ocean("Ocean", listOf(Color(0xFF0B3D91), Color(0xFF0096C7), Color(0xFF90E0EF))),
    Toxic("Toxic", listOf(Color(0xFFB6FF00), Color(0xFF00FF85), Color(0xFF00C2A8))),
    Gold("Gold", listOf(Color(0xFFFFE066), Color(0xFFFFB300), Color(0xFFFF6F00))),
    Ice("Ice", listOf(Color(0xFF1DE9B6), Color(0xFF7DF9FF), Color(0xFF00B0FF))),
    Violet("Violet", listOf(Color(0xFF7B2FF7), Color(0xFFC03CFF), Color(0xFFFF4FD8))),
    Tricolor("Red, white, blue", listOf(Color(0xFFFF3B4E), Color(0xFFFFFFFF), Color(0xFF3B6BFF))),
    Prism("Prism", listOf(Color(0xFFFF2E97), Color(0xFF8E5CFF), Color(0xFF00B3FF), Color(0xFF00E5A8), Color(0xFFFFE066), Color(0xFFFF5A5F))),
}

/** Visualizer appearance chosen in the settings. */
data class WaveLook(val style: WaveStyle = WaveStyle.Bars, val colors: WaveColors = WaveColors.Accent, val fixed: Color = SWATCHES[0]) {
    companion object {
        const val KEY_STYLE = "wave_style"
        const val KEY_COLORS = "wave_colors"
        const val KEY_FIXED = "wave_fixed_color"

        /** Colours offered for [WaveColors.Fixed]. */
        val SWATCHES = listOf(
            Color(0xFFFFC21A), Color(0xFFFF5A5F), Color(0xFFFF2E97), Color(0xFFB03CFF), Color(0xFF5B7CFF),
            Color(0xFF00B3FF), Color(0xFF00E5A8), Color(0xFFB6FF00), Color(0xFFFFFFFF), Color(0xFFFF8A00),
        )

        fun read(store: KeyValueStore) = WaveLook(
            style = WaveStyle.entries.find { it.name == store.getString(KEY_STYLE) } ?: WaveStyle.Bars,
            colors = WaveColors.entries.find { it.name == store.getString(KEY_COLORS) } ?: WaveColors.Accent,
            fixed = store.getInt(KEY_FIXED)?.let { Color(it) } ?: SWATCHES[0],
        )
    }
}

/**
 * Live visualizer of the output level: each column is one 33 ms sample, newest on the right
 * (in the centre for [WaveStyle.Mirror]). Drawn in one of the [WaveStyle] shapes with the
 * [WaveColors] palette. Sampling stops when not playing or when the window is hidden, so
 * it costs nothing in the background. [level] returns 0..1 (null = unknown).
 */
@Composable
fun Waveform(
    level: () -> Float?,
    playing: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    bars: Int = 72,
    look: WaveLook = WaveLook(),
    cover: ImageHolder? = null,
) {
    // Nothing to draw while the window is minimized or in the tray.
    val active = playing && LocalUiActive.current
    val samples = remember(bars) { FloatArray(bars) }
    var tick by remember { mutableIntStateOf(0) }
    var coverColor by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(cover, look.colors) {
        coverColor = if (look.colors == WaveColors.Cover) dev.echodesktop.app.ui.player.Palette.dominant(cover) else null
    }
    LaunchedEffect(active, bars) {
        var smooth = 0f
        // Normalisation around the track's own loudness: a slow average and a slow average
        // deviation of the level, so a loud compressed master and a quiet one both move.
        // (A min/max tracker got stuck at full height when the level sat near the top.)
        var mean = -1f
        var dev = 0.02f
        while (true) {
            val raw = if (active) level() ?: 0f else 0f
            val target = if (active && raw > 0.05f) {
                if (mean < 0f) mean = raw
                mean += (raw - mean) * 0.03f
                dev += (abs(raw - mean) - dev) * 0.03f
                val z = (raw - mean) / max(dev * 2.2f, 0.012f)
                (0.5f + 0.45f * z).coerceIn(0.08f, 1f)
            } else {
                0f
            }
            // Fast attack, quick release: beats show at once and fall back between them.
            smooth = if (target > smooth) target else smooth * 0.45f + target * 0.55f
            System.arraycopy(samples, 1, samples, 0, bars - 1)
            samples[bars - 1] = smooth
            tick++
            if (!active && samples.all { it < 0.01f }) break
            // 10 updates per second in energy saver mode.
            kotlinx.coroutines.delay(EnergySaver.frameMs(DECOR_FRAME_MS))
        }
    }
    // Reused every frame: no allocation while drawing.
    val paths = remember { Array(3) { Path() } }
    Canvas(modifier) {
        val t = tick // Redraw on every new sample.
        drawWave(look, samples, coverColor ?: color, t, paths)
    }
}

/** Draws [samples] (0..1, oldest first) in the [look]'s shape; [paths] holds at least 3 reusable paths. */
internal fun DrawScope.drawWave(look: WaveLook, samples: FloatArray, color: Color, tick: Int, paths: Array<Path>) {
    if (samples.size < 2) return
    val paint = WavePaint(look, color, tick)
    when (look.style) {
        WaveStyle.Bars -> drawBars(samples, paint)
        WaveStyle.Mirror -> drawMirror(samples, paint)
        WaveStyle.Ribbon -> drawRibbon(samples, paint, paths[0])
        WaveStyle.Neon -> drawNeon(samples, paint, paths[0])
        WaveStyle.Particles -> drawParticles(samples, paint)
        WaveStyle.Led -> drawLed(samples, paint)
        WaveStyle.Helix -> drawHelix(samples, paint)
        WaveStyle.Needles -> drawNeedles(samples, paint)
        WaveStyle.Scope -> drawScope(samples, paint, paths[0])
        WaveStyle.Equalizer -> drawEqualizer(samples, paint)
        WaveStyle.Flames -> drawFlames(samples, paint, paths[0])
        WaveStyle.Hills -> drawHills(samples, paint, paths)
        WaveStyle.Layers -> drawLayers(samples, paint, paths)
        WaveStyle.Strings -> drawStrings(samples, paint, paths[0])
        WaveStyle.GlowBars -> drawGlowBars(samples, paint)
        WaveStyle.Spikes -> drawSpikes(samples, paint, paths[0])
        WaveStyle.Dust -> drawDust(samples, paint)
        WaveStyle.Comb -> drawComb(samples, paint)
    }
}

/** Colour of a point from its horizontal position [x] (0..1) and its level [v] (0..1). */
private class WavePaint(val look: WaveLook, val base: Color, val tick: Int) {
    fun at(x: Float, v: Float): Color = when (look.colors) {
        WaveColors.Accent, WaveColors.Cover -> base
        WaveColors.Fixed -> look.fixed
        WaveColors.Energy -> hsv(220f - 220f * v.coerceIn(0f, 1f), 0.85f, 1f)
        WaveColors.Rainbow -> hsv((x * 300f + tick * 2f) % 360f, 0.75f, 1f)
        else -> gradient(look.colors.stops, x)
    }

    /** Horizontal brush for the filled and stroked shapes. */
    fun brush(width: Float, avg: Float): Brush = Brush.horizontalGradient(List(6) { at(it / 5f, avg) }, 0f, width)

    private fun gradient(stops: List<Color>, x: Float): Color {
        val p = x.coerceIn(0f, 1f) * (stops.size - 1)
        val i = floor(p).toInt().coerceAtMost(stops.size - 2)
        return lerp(stops[i], stops[i + 1], p - i)
    }

    private fun hsv(h: Float, s: Float, v: Float) = Color.hsv(((h % 360f) + 360f) % 360f, s, v)
}

/** Older samples (left) fade out. */
private fun fade(i: Int, n: Int) = 0.35f + 0.65f * (i + 1) / n

private fun DrawScope.drawBars(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val barWidth = floor((step * 0.6f).coerceAtLeast(1f))
    val mid = size.height / 2
    samples.forEachIndexed { i, v ->
        val h = max(1f, round(v * size.height / 2))
        val x = floor(i * step + (step - barWidth) / 2)
        drawRoundRect(
            paint.at(i / (n - 1f), v).copy(alpha = fade(i, n)), Offset(x, mid - h), Size(barWidth, h * 2), CornerRadius(barWidth / 2, barWidth / 2),
        )
    }
}

/** Newest sample in the centre, the history spreading out to both sides. */
private fun DrawScope.drawMirror(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val half = size.width / 2
    val step = half / n
    val barWidth = floor((step * 0.7f).coerceAtLeast(1f))
    val mid = size.height / 2
    for (k in 0 until n) {
        val v = samples[n - 1 - k]
        val h = max(1f, round(v * size.height / 2))
        val alpha = 1f - 0.7f * k / n
        val c = paint.at(0.5f + 0.5f * k / n, v).copy(alpha = alpha)
        val off = k * step
        drawRect(c, Offset(floor(half + off), mid - h), Size(barWidth, h * 2))
        drawRect(c, Offset(floor(half - off - barWidth), mid - h), Size(barWidth, h * 2))
    }
}

/** Smooth curve through the samples, from [mid] by [sign] (−1 up, +1 down). */
private fun Path.curve(samples: FloatArray, width: Float, mid: Float, amp: Float, sign: Float, moveFirst: Boolean) {
    val n = samples.size
    val step = width / (n - 1)
    var px = 0f
    var py = mid + sign * samples[0] * amp
    if (moveFirst) moveTo(px, py) else lineTo(px, py)
    for (i in 1 until n) {
        val x = i * step
        val y = mid + sign * samples[i] * amp
        quadraticTo(px, py, (px + x) / 2, (py + y) / 2)
        px = x; py = y
    }
    lineTo(px, py)
}

private fun DrawScope.drawRibbon(samples: FloatArray, paint: WavePaint, path: Path) {
    val mid = size.height / 2
    val amp = size.height / 2
    path.reset()
    path.curve(samples, size.width, mid, amp, -1f, true)
    // Lower edge, right to left.
    val reversed = samples.reversedArray()
    path.lineTo(size.width, mid + reversed[0] * amp)
    val n = samples.size
    val step = size.width / (n - 1)
    var px = size.width
    var py = mid + reversed[0] * amp
    for (i in 1 until n) {
        val x = size.width - i * step
        val y = mid + reversed[i] * amp
        path.quadraticTo(px, py, (px + x) / 2, (py + y) / 2)
        px = x; py = y
    }
    path.close()
    drawPath(path, paint.brush(size.width, samples.average().toFloat()), alpha = 0.85f)
}

private fun DrawScope.drawNeon(samples: FloatArray, paint: WavePaint, path: Path) {
    val mid = size.height / 2
    val amp = size.height / 2 - 2f
    val brush = paint.brush(size.width, samples.average().toFloat())
    path.reset()
    path.curve(samples, size.width, mid, amp, -1f, true)
    path.curve(samples, size.width, mid, amp, 1f, true)
    // Wide faint stroke as the glow, thin bright one on top.
    drawPath(path, brush, alpha = 0.25f, style = Stroke(width = 6f, cap = StrokeCap.Round))
    drawPath(path, brush, style = Stroke(width = 1.6f, cap = StrokeCap.Round))
}

private fun DrawScope.drawParticles(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val mid = size.height / 2
    val phase = paint.tick * 0.18f
    val maxR = (size.height / 6).coerceAtMost(step * 1.4f)
    samples.forEachIndexed { i, v ->
        if (v < 0.02f) return@forEachIndexed
        val x = i * step + step / 2
        val y = mid + sin(i * 0.55f + phase) * v * (size.height / 2 - maxR)
        drawCircle(paint.at(i / (n - 1f), v).copy(alpha = fade(i, n)), max(0.8f, v * maxR), Offset(x, y))
    }
}

/** Segmented columns, like a hardware level meter. */
private fun DrawScope.drawLed(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val barWidth = floor((step * 0.75f).coerceAtLeast(1f))
    val seg = 3f
    val gap = 1f
    val count = (size.height / (seg + gap)).toInt().coerceAtLeast(1)
    samples.forEachIndexed { i, v ->
        val lit = round(v * count).toInt()
        val x = floor(i * step + (step - barWidth) / 2)
        for (s in 0 until lit) {
            val level = (s + 1f) / count
            val y = size.height - (s + 1) * (seg + gap)
            // In energy mode each segment takes the colour of its own height (green, amber, red).
            val c = if (paint.look.colors == WaveColors.Energy) Color.hsv(130f - 130f * level, 0.9f, 1f) else paint.at(i / (n - 1f), level)
            drawRect(c.copy(alpha = fade(i, n)), Offset(x, y), Size(barWidth, seg))
        }
    }
}

/** Two strands twisting around the middle line, their width following the level. */
private fun DrawScope.drawHelix(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val mid = size.height / 2
    val phase = paint.tick * 0.12f
    val amp = size.height / 2 - 2f
    samples.forEachIndexed { i, v ->
        val x = i * step + step / 2
        val a = sin(i * 0.32f + phase) * max(v, 0.06f) * amp
        val c = paint.at(i / (n - 1f), v).copy(alpha = fade(i, n))
        if (i % 3 == 0) drawLine(c.copy(alpha = c.alpha * 0.35f), Offset(x, mid - a), Offset(x, mid + a), strokeWidth = 1f)
        val r = 1.1f + v * 1.6f
        drawCircle(c, r, Offset(x, mid - a))
        drawCircle(c.copy(alpha = c.alpha * 0.7f), r, Offset(x, mid + a))
    }
}

/** Thin, dense lines mirrored around the middle, like a recorder's waveform. */
private fun DrawScope.drawNeedles(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val w = max(1f, step * 0.3f)
    val mid = size.height / 2
    samples.forEachIndexed { i, v ->
        val h = max(0.5f, v * (size.height / 2 - 1f))
        val x = floor(i * step + step / 2) + 0.5f
        drawLine(paint.at(i / (n - 1f), v).copy(alpha = fade(i, n)), Offset(x, mid - h), Offset(x, mid + h), strokeWidth = w)
    }
}

/** Sharp zig-zag line with a faint glow, like an oscilloscope trace. */
private fun DrawScope.drawScope(samples: FloatArray, paint: WavePaint, path: Path) {
    val n = samples.size
    val step = size.width / (n - 1)
    val mid = size.height / 2
    val amp = size.height / 2 - 2f
    path.reset()
    path.moveTo(0f, mid)
    for (i in 0 until n) {
        val sign = if (i % 2 == 0) -1f else 1f
        path.lineTo(i * step, mid + sign * samples[i] * amp)
    }
    val brush = paint.brush(size.width, samples.average().toFloat())
    drawPath(path, brush, alpha = 0.22f, style = Stroke(width = 4f))
    drawPath(path, brush, style = Stroke(width = 1.4f))
}

/** Columns rising from the bottom, like a graphic equalizer. */
private fun DrawScope.drawEqualizer(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val barWidth = floor((step * 0.55f).coerceAtLeast(1f))
    samples.forEachIndexed { i, v ->
        val h = max(1f, round(v * size.height))
        val x = floor(i * step + (step - barWidth) / 2)
        drawRect(paint.at(i / (n - 1f), v).copy(alpha = fade(i, n)), Offset(x, size.height - h), Size(barWidth, h))
    }
}

/** Pointed tongues rising from the bottom, filled in one pass. */
private fun DrawScope.drawFlames(samples: FloatArray, paint: WavePaint, path: Path) {
    val n = samples.size
    val step = size.width / n
    val bottom = size.height
    path.reset()
    path.moveTo(0f, bottom)
    samples.forEachIndexed { i, v ->
        val x = i * step
        val tip = bottom - max(1f, v * size.height)
        // Slightly curved sides so the spikes look like flames, not a saw.
        path.quadraticTo(x + step * 0.35f, bottom - (bottom - tip) * 0.35f, x + step * 0.5f, tip)
        path.quadraticTo(x + step * 0.65f, bottom - (bottom - tip) * 0.35f, x + step, bottom)
    }
    path.close()
    drawPath(path, paint.brush(size.width, samples.average().toFloat()), alpha = 0.9f)
}

/** Smooth curve through n points of height [y], across [width]. */
private inline fun Path.smooth(n: Int, width: Float, moveFirst: Boolean, y: (Int) -> Float) {
    val step = width / (n - 1)
    var px = 0f
    var py = y(0)
    if (moveFirst) moveTo(px, py) else lineTo(px, py)
    for (i in 1 until n) {
        val x = i * step
        val yi = y(i)
        quadraticTo(px, py, (px + x) / 2, (py + yi) / 2)
        px = x; py = yi
    }
    lineTo(px, py)
}

/** Sample [i] of a layer shifted by [shift] columns (older layers lag behind). */
private fun FloatArray.lagged(i: Int, shift: Int) = this[(i - shift).coerceAtLeast(0)]

/** Overlapping translucent hills standing on the bottom edge. */
private fun DrawScope.drawHills(samples: FloatArray, paint: WavePaint, paths: Array<Path>) {
    val n = samples.size
    val bottom = size.height
    val brush = paint.brush(size.width, samples.average().toFloat())
    for (k in paths.indices.reversed()) {
        val path = paths[k]
        val scale = 1f - 0.22f * k
        val shift = k * 3
        path.reset()
        path.moveTo(0f, bottom)
        path.smooth(n, size.width, false) { bottom - samples.lagged(it, shift) * size.height * scale }
        path.lineTo(size.width, bottom)
        path.close()
        drawPath(path, brush, alpha = 0.3f + 0.25f * (paths.size - 1 - k))
    }
}

/** Translucent smooth waves mirrored around the middle, stacked in layers. */
private fun DrawScope.drawLayers(samples: FloatArray, paint: WavePaint, paths: Array<Path>) {
    val n = samples.size
    val mid = size.height / 2
    val amp = size.height / 2
    val brush = paint.brush(size.width, samples.average().toFloat())
    val step = size.width / (n - 1)
    for (k in paths.indices.reversed()) {
        val path = paths[k]
        val scale = 1f - 0.25f * k
        val shift = k * 4
        path.reset()
        path.smooth(n, size.width, true) { mid - samples.lagged(it, shift) * amp * scale }
        // Lower edge, right to left.
        var px = size.width
        var py = mid + samples.lagged(n - 1, shift) * amp * scale
        path.lineTo(px, py)
        for (j in 1 until n) {
            val x = size.width - j * step
            val y = mid + samples.lagged(n - 1 - j, shift) * amp * scale
            path.quadraticTo(px, py, (px + x) / 2, (py + y) / 2)
            px = x; py = y
        }
        path.close()
        drawPath(path, brush, alpha = 0.28f + 0.2f * (paths.size - 1 - k))
    }
}

/** Several thin threads weaving around the middle, their swing following the level. */
private fun DrawScope.drawStrings(samples: FloatArray, paint: WavePaint, path: Path) {
    val n = samples.size
    val mid = size.height / 2
    val amp = size.height / 2 - 1f
    val phase = paint.tick * 0.1f
    val brush = paint.brush(size.width, samples.average().toFloat())
    for (k in 0 until STRINGS) {
        val off = k * 1.3f
        path.reset()
        path.smooth(n, size.width, true) { mid + sin(it * 0.22f + phase + off) * max(samples[it], 0.04f) * amp * (1f - 0.12f * k) }
        drawPath(path, brush, alpha = 0.9f - 0.13f * k, style = Stroke(width = 1.1f))
    }
}

private const val STRINGS = 5

/** Mirrored bars, bright in the middle and soft towards the tips (three nested layers, no gradient). */
private fun DrawScope.drawGlowBars(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val barWidth = floor((step * 0.7f).coerceAtLeast(1f))
    val mid = size.height / 2
    val r = CornerRadius(barWidth / 2, barWidth / 2)
    samples.forEachIndexed { i, v ->
        val h = max(1f, v * size.height / 2)
        val x = floor(i * step + (step - barWidth) / 2)
        val c = paint.at(i / (n - 1f), v)
        val a = fade(i, n)
        drawRoundRect(c.copy(alpha = a * 0.25f), Offset(x, mid - h), Size(barWidth, h * 2), r)
        drawRoundRect(c.copy(alpha = a * 0.5f), Offset(x, mid - h * 0.66f), Size(barWidth, h * 1.32f), r)
        drawRoundRect(c.copy(alpha = a), Offset(x, mid - h * 0.33f), Size(barWidth, h * 0.66f), r)
    }
}

/** Filled jagged shape mirrored around the middle: tall and short points alternate. */
private fun DrawScope.drawSpikes(samples: FloatArray, paint: WavePaint, path: Path) {
    val n = samples.size
    val step = size.width / (n - 1)
    val mid = size.height / 2
    val amp = size.height / 2
    fun reach(i: Int) = samples[i] * amp * (if (i % 2 == 0) 1f else 0.35f)
    path.reset()
    path.moveTo(0f, mid)
    for (i in 0 until n) path.lineTo(i * step, mid - reach(i))
    for (i in n - 1 downTo 0) path.lineTo(i * step, mid + reach(i))
    path.close()
    drawPath(path, paint.brush(size.width, samples.average().toFloat()), alpha = 0.9f)
}

/** Repeatable pseudo-random value in 0..1. */
private fun noise(a: Int, b: Int, t: Int): Float {
    val h = sin(a * 12.9898f + b * 78.233f + t * 0.37f) * 43758.547f
    return h - floor(h)
}

/** Faint needles with specks of light scattered within the level. */
private fun DrawScope.drawDust(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val mid = size.height / 2
    val amp = size.height / 2 - 1.5f
    samples.forEachIndexed { i, v ->
        val x = i * step + step / 2
        val c = paint.at(i / (n - 1f), v)
        val a = fade(i, n)
        val h = v * amp
        drawLine(c.copy(alpha = a * 0.35f), Offset(x, mid - h), Offset(x, mid + h), strokeWidth = 1f)
        for (k in 0 until DUST_SPECKS) {
            val y = mid + (noise(i, k, paint.tick) * 2f - 1f) * h * 1.15f
            drawCircle(c.copy(alpha = a * (0.6f + 0.4f * noise(k, i, 0))), 0.8f + v, Offset(x + (noise(k, i, paint.tick) - 0.5f) * step, y))
        }
    }
}

private const val DUST_SPECKS = 2

/** Evenly spaced rounded lines on a thin centre line. */
private fun DrawScope.drawComb(samples: FloatArray, paint: WavePaint) {
    val n = samples.size
    val step = size.width / n
    val mid = size.height / 2
    val brush = paint.brush(size.width, samples.average().toFloat())
    drawLine(brush, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 1f, alpha = 0.5f)
    for (i in 0 until n step 2) {
        val v = samples[i]
        val h = max(1f, v * (size.height / 2 - 1.5f))
        val x = floor(i * step + step / 2) + 0.5f
        drawLine(paint.at(i / (n - 1f), v).copy(alpha = fade(i, n)), Offset(x, mid - h), Offset(x, mid + h), strokeWidth = 1.6f, cap = StrokeCap.Round)
    }
}
