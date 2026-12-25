package dev.echodesktop.app.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.app.ui.components.DECOR_FRAME_MS
import dev.echodesktop.app.ui.components.LocalUiActive
import dev.echodesktop.app.ui.components.nextBeat
import dev.echodesktop.app.ui.isDark
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.core.playback.PlayerController
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp

/** Position between two reports of the player (every 200 ms), so that the light crosses a word without steps. */
internal class LyricClock(private val player: PlayerController) {
    private var reported = -1L
    private var base = 0f
    private var at = 0L

    val isPaused: Boolean get() = player.engineState.value.isPaused

    fun now(nanos: Long = System.nanoTime()): Long {
        val engine = player.engineState.value
        val shown = base + if (engine.isPaused) 0f else ((nanos - at) / 1e6f).coerceAtMost(MAX_GUESS_MS)
        if (engine.isPaused || engine.isBuffering || abs(engine.positionMs - shown) > JUMP_MS) {
            base = engine.positionMs.toFloat(); at = nanos
        } else if (engine.positionMs != reported) {
            // Small differences are caught up gently: the light never goes back.
            base = shown + (engine.positionMs - shown) * 0.3f; at = nanos
        }
        reported = engine.positionMs
        return base.toLong() + (if (engine.isPaused) 0 else ((nanos - at) / 1_000_000).coerceAtMost(MAX_GUESS_MS.toLong()))
    }

    private companion object {
        const val MAX_GUESS_MS = 400f
        const val JUMP_MS = 500f
    }
}

/** Letters of a word in its line, and its times. */
internal class SungWord(val from: Int, val to: Int, val start: Long, val end: Long)

/** The words of a line of this [text]; empty when their letters are not those of the line. */
internal fun sungWords(text: String, words: List<Lyrics.Item>): List<SungWord> {
    if (words.isEmpty() || words.joinToString("") { it.text }.trimEnd() != text.trimEnd()) return emptyList()
    var at = 0
    return words.mapNotNull { w ->
        val from = at + (w.text.length - w.text.trimStart().length)
        val to = at + w.text.trimEnd().length
        at += w.text.length
        if (to <= from || w.startTime < 0) null else SungWord(from, to, w.startTime, maxOf(w.endTime, w.startTime + 1))
    }
}

/** How much a word is raised at [position]: it jumps up with a small bounce when sung, then settles. */
internal fun swell(position: Long, start: Long, end: Long): Float {
    if (position <= start) return 0f
    val since = (position - start).toFloat()
    val up = 1 - exp(-since / 90f) * cos(since / 85f)
    return if (position <= end) up else up * exp(-(position - end) / 180f)
}

/** Colours of words not yet sung, sung, and of the edge of the light. */
internal class LyricLight(val waiting: Color, val sung: Color, val edge: Color)

@Composable
internal fun lyricLight(): LyricLight {
    val c = MaterialTheme.colorScheme
    return remember(c) {
        if (c.isDark) LyricLight(lerp(c.onSurfaceVariant, c.surface, 0.35f), lerp(c.primary, Color.White, 0.72f), Color.White)
        else LyricLight(lerp(c.onSurfaceVariant, c.surface, 0.35f), c.primary, c.tertiary)
    }
}

/** Draws the text of a line word by word at the position of the [clock], instead of all in one colour. */
@Composable
internal fun Modifier.wordLight(active: Boolean, words: List<SungWord>, layout: () -> TextLayoutResult?, clock: LyricClock, light: LyricLight): Modifier {
    if (!active || words.isEmpty()) return this
    var position by remember { mutableLongStateOf(clock.now()) }
    val seen = LocalUiActive.current
    LaunchedEffect(seen) {
        while (seen) {
            position = clock.now() + WORD_LEAD_MS
            if (clock.isPaused) kotlinx.coroutines.delay(200) else nextBeat(EnergySaver.frameMs(DECOR_FRAME_MS))
        }
    }
    return drawWithContent { layout()?.let { drawWords(it, words, position, light) } ?: drawContent() }
}

/** The sound leaves the speakers a little after the position, but a light that is late looks worse than one that is early. */
private const val WORD_LEAD_MS = 80L

private fun DrawScope.drawWords(layout: TextLayoutResult, words: List<SungWord>, position: Long, light: LyricLight) {
    val length = layout.layoutInput.text.length
    for (w in words) {
        val to = w.to.coerceAtMost(length)
        if (w.from >= to) continue
        val progress = ((position - w.start).toFloat() / (w.end - w.start)).coerceIn(0f, 1f)
        val raised = if (EnergySaver.active) 0f else swell(position, w.start, w.end)
        val rightToLeft = layout.getBidiRunDirection(w.from) == ResolvedTextDirection.Rtl
        // A very long word can cross two rows: one box in each.
        for (row in layout.getLineForOffset(w.from)..layout.getLineForOffset(to - 1)) {
            val a = layout.getBoundingBox(maxOf(w.from, layout.getLineStart(row)))
            val b = layout.getBoundingBox(minOf(to, layout.getLineEnd(row, visibleEnd = true).coerceAtLeast(1)) - 1)
            val box = Rect(minOf(a.left, b.left), layout.getLineTop(row), maxOf(a.right, b.right), layout.getLineBottom(row))
            val brush = when {
                progress <= 0f -> SolidColor(light.waiting)
                progress >= 1f -> SolidColor(light.sung)
                else -> {
                    val soft = 0.18f
                    val p = progress * (1 + soft) - soft / 2
                    Brush.horizontalGradient(
                        0f to light.sung, (p - soft).coerceIn(0f, 1f) to light.sung, p.coerceIn(0f, 1f) to light.edge,
                        (p + soft / 2).coerceIn(0f, 1f) to light.waiting, 1f to light.waiting,
                        startX = if (rightToLeft) box.right else box.left, endX = if (rightToLeft) box.left else box.right,
                    )
                }
            }
            val scale = 1f + 0.05f * raised
            val lift = 2.dp.toPx() * raised
            withTransform({
                translate(0f, -lift)
                scale(scale, scale, Offset(box.center.x, box.bottom))
            }) {
                if (raised > 0.05f) drawGlow(box, light.edge.copy(alpha = (0.2f * raised).coerceIn(0f, 1f)))
                clipRect(box.left - 1f, box.top - 4f, box.right + 1f, box.bottom + 4f) { drawText(layout, brush) }
            }
        }
    }
}

/** A soft halo behind one word. */
private fun DrawScope.drawGlow(box: Rect, color: Color) {
    val radius = box.width / 2 + 10.dp.toPx()
    withTransform({ scale(1f, (box.height / (2 * radius)).coerceAtMost(1f), box.center) }) {
        drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), box.center, radius), radius, box.center)
    }
}

/**
 * Line of lyrics in the Material 3 look. The sung one is larger; with the times of its words, a
 * light crosses them one after the other. With the time of the line alone, the whole line lights
 * up at once: the voice is never guessed.
 */
@Composable
internal fun ExpressiveLyricLine(
    text: String, words: List<Lyrics.Item>, clock: LyricClock, distance: Int?, focus: Boolean, timed: Boolean, size: Float, modifier: Modifier, onClick: (() -> Unit)?,
) {
    val light = lyricLight()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val current = distance == 0
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scale by animateFloatAsState(if (current) LINE_SCALE else 1f, Springs.default())
    val alpha by animateFloatAsState(
        when {
            distance == null || current || hovered || !focus -> 1f
            distance < 0 -> 0.55f
            else -> (1f - 0.13f * (distance - 1)).coerceAtLeast(0.45f)
        }, Springs.effects(),
    )
    val ink by animateColorAsState(if (!timed || current || (distance ?: 1) < 0) light.sung else light.waiting, Springs.effects())
    val shown = text.ifBlank { "♪" }
    val sung = remember(text, words) { sungWords(text, words) }
    var layout by remember(shown) { mutableStateOf<TextLayoutResult?>(null) }
    BasicText(
        shown,
        // Room for the larger size is kept from the start, so that a line never wraps differently once sung.
        modifier = modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(hover, null, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = (size * 0.42f).dp)
            .wrapContentWidth(Alignment.Start).fillMaxWidth(1f / LINE_SCALE)
            .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(if (rightToLeft) 1f else 0f, 0.5f) }
            .wordLight(current && timed, sung, { layout }, clock, light),
        style = LocalTextStyle.current.merge(
            fontFamily = MaterialTheme.typography.titleLarge.fontFamily, fontSize = size.sp, lineHeight = (size * 1.3f).sp, fontWeight = FontWeight.Bold,
        ),
        onTextLayout = { layout = it },
        color = { ink.copy(alpha = alpha.coerceIn(0f, 1f)) },
    )
}

/** Size of the sung line next to the others. */
private const val LINE_SCALE = 1.22f
