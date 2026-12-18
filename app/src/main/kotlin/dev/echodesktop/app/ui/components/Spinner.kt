package dev.echodesktop.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.sin

/**
 * Loading indicator with the look of the Material one, animated at [DECOR_FRAME_MS] instead of
 * every display frame: an indeterminate Material spinner repaints the whole window at the screen
 * rate (240 times a second on a 240 Hz screen), which kept a core ~20 % busy while a section
 * loaded. Frozen while the window is hidden or minimized. [tag] names it in the CPU log.
 */
@Composable
fun Spinner(
    modifier: Modifier = Modifier,
    tag: String,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 4.dp,
    size: Dp = 40.dp,
) {
    val active = LocalUiActive.current
    var now by remember { mutableLongStateOf(System.nanoTime()) }
    DisposableEffect(tag) {
        val id = Any()
        ActiveSpinners.shown[id] = tag
        onDispose { ActiveSpinners.shown.remove(id) }
    }
    LaunchedEffect(active) {
        while (active) {
            now = System.nanoTime()
            awaitDecorFrame()
        }
    }
    Canvas(modifier.size(size).then(if (PerfFlags.layers) Modifier.graphicsLayer() else Modifier)) {
        val t = now / 1e9
        val rotation = ((t * 300) % 360).toFloat()
        val sweep = (150 + 120 * sin(t * PI)).toFloat() // breathes between 30° and 270°
        val inset = strokeWidth.toPx() / 2
        drawArc(
            color = color,
            startAngle = rotation,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(this.size.width - inset * 2, this.size.height - inset * 2),
            style = Stroke(strokeWidth.toPx(), cap = StrokeCap.Round),
        )
    }
}

/** Spinners on screen, listed by the CPU watchdog when Echo stays busy. */
object ActiveSpinners {
    internal val shown = ConcurrentHashMap<Any, String>()
    fun describe(): String = shown.values.groupingBy { it }.eachCount().entries.joinToString { "${it.key}×${it.value}" }
}
