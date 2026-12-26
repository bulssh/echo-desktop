package dev.echodesktop.app.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.app.ui.components.DECOR_FRAME_MS
import dev.echodesktop.app.ui.components.LocalUiActive
import dev.echodesktop.app.ui.components.nextBeat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Position of the [clock], read at each beat of the animations while the window can be seen. */
@Composable
internal fun lyricPosition(clock: LyricClock): LongState {
    val position = remember(clock) { mutableLongStateOf(clock.now()) }
    val seen = LocalUiActive.current
    LaunchedEffect(clock, seen) {
        while (seen) {
            position.longValue = clock.now()
            if (clock.isPaused) kotlinx.coroutines.delay(200) else nextBeat(EnergySaver.frameMs(DECOR_FRAME_MS))
        }
    }
    return position
}

/**
 * Notes that take the place of the sung line while the music plays alone. They bounce one after the other, and light up
 * in turn: the last one is lit when the voice comes back. Still, small and dim when it is not their turn.
 */
@Composable
internal fun LyricNotes(line: Lyrics.Item, playing: Boolean, clock: LyricClock?, height: Dp, waiting: Color, lit: Color, halo: Color = Color.Transparent, modifier: Modifier = Modifier) {
    val position = if (playing && clock != null) lyricPosition(clock) else null
    Canvas(modifier.size(height * WIDTH, height)) {
        val now = position?.longValue
        val unit = size.height * NOTE_HEIGHT
        NOTES.forEachIndexed { i, note ->
            val progress = if (now == null) 0f else (now - line.startTime).toFloat() / (line.endTime - line.startTime).coerceAtLeast(1)
            val light = if (now == null) 0f else FIRST_LIGHT + (1 - FIRST_LIGHT) * (progress * NOTES.size - i).coerceIn(0f, 1f)
            // The bounce grows from nothing, so that the notes do not jump when their turn comes.
            val bounce = if (now == null || EnergySaver.active) 0f else {
                abs(sin(((now - line.startTime) / BOUNCE_MS - i / 3f) * PI.toFloat())) * ((now - line.startTime) / 400f).coerceIn(0f, 1f)
            }
            withTransform({
                translate(unit * (0.1f + 0.95f * i), size.height - unit * 1.04f - bounce * (size.height - unit * 1.08f))
                scale(unit, unit, Offset.Zero)
            }) {
                if (halo.alpha > 0f) withTransform({ translate(0f, 0.06f) }) { drawPath(note, halo) }
                drawPath(note, lerp(waiting, lit, light))
            }
        }
    }
}

/** A break in the list of lyrics, as high as a line of this [size]. */
@Composable
internal fun LyricBreakLine(line: Lyrics.Item, distance: Int?, clock: LyricClock, size: Float, start: Dp, waiting: Color, lit: Color, modifier: Modifier, onClick: () -> Unit) {
    val current = distance == 0
    val alpha by animateFloatAsState(if (current) 1f else 0.4f, tween(450))
    val scale by animateFloatAsState(if (current) 1f else 0.7f, tween(450))
    LyricNotes(
        line, current, clock, (size * 1.5f).dp, waiting, lit,
        modifier = modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = start, vertical = (size * 0.4f).dp).height((size * 1.5f).dp).wrapContentWidth(Alignment.Start)
            .graphicsLayer { this.alpha = alpha; scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0.5f) },
    )
}

private const val WIDTH = 2.3f
private const val NOTE_HEIGHT = 0.72f
private const val FIRST_LIGHT = 0.3f
private const val BOUNCE_MS = 700f

/** One note, two joined ones, one note: drawn, since fonts do not all have them. In a square of side 1. */
private val NOTES: List<Path> by lazy { listOf(single(), pair(), single()) }

private fun head(x: Float) = Path().apply {
    addOval(Rect(-0.17f, -0.125f, 0.17f, 0.125f))
    transform(Matrix().apply { translate(x, 0.84f); rotateZ(-22f) })
}

private fun joined(vararg parts: Path): Path = parts.reduce { all, part -> Path().apply { op(all, part, PathOperation.Union) } }

private fun bar(left: Float, top: Float, right: Float, bottom: Float) = Path().apply { addRect(Rect(left, top, right, bottom)) }

private fun single() = joined(
    head(0.27f), bar(0.36f, 0.04f, 0.44f, 0.82f),
    Path().apply {
        moveTo(0.36f, 0.04f); lineTo(0.44f, 0.04f)
        cubicTo(0.48f, 0.24f, 0.78f, 0.3f, 0.66f, 0.62f)
        cubicTo(0.67f, 0.42f, 0.54f, 0.36f, 0.4f, 0.34f)
        close()
    },
)

private fun pair() = joined(
    head(0.17f), head(0.69f), bar(0.26f, 0.12f, 0.34f, 0.82f), bar(0.78f, 0.04f, 0.86f, 0.82f),
    Path().apply { moveTo(0.26f, 0.12f); lineTo(0.86f, 0.02f); lineTo(0.86f, 0.2f); lineTo(0.26f, 0.3f); close() },
)
