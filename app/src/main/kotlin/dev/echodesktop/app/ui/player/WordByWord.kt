package dev.echodesktop.app.ui.player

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.echodesktop.app.ui.components.animateColorCalmly
import dev.echodesktop.app.ui.components.animateFloatCalmly
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.app.energy.EnergySaver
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
    val down = if (position <= end) up else up * exp(-(position - end) / 180f)
    // Nobody sees the rest, and letters whose size changes are drawn anew for each frame.
    return if (position > end && down < 0.02f) 0f else down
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
    val position by lyricPosition(clock)
    // The parts are kept as long as the line is: no cache on top.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return drawWithCache {
        val parts = layout()?.let { wordParts(it, words, measurer) }
        onDrawWithContent { if (parts == null) drawContent() else drawWords(parts, position + WORD_LEAD_MS, light) }
    }
}

/** The sound leaves the speakers a little after the position, but a light that is late looks worse than one that is early. */
private const val WORD_LEAD_MS = 80L

/** What a word has in one row of its line: its [box] there, and its letters alone, whose top left corner goes [at] a place of the line. */
internal class WordPart(val word: SungWord, val box: Rect, val letters: TextLayoutResult, val at: Offset, val rightToLeft: Boolean, val clipped: Boolean)

/**
 * The [words] of a line, each laid out alone. Cutting them out of the whole line would also take the ends of the
 * letters that reach into their box, those of the row above (g, y) or of the word beside.
 */
internal fun wordParts(line: TextLayoutResult, words: List<SungWord>, measurer: TextMeasurer): List<WordPart> {
    val input = line.layoutInput
    return words.flatMap { w ->
        val to = w.to.coerceAtMost(input.text.length)
        if (w.from >= to) return@flatMap emptyList()
        // A very long word can cross two rows: one part in each.
        (line.getLineForOffset(w.from)..line.getLineForOffset(to - 1)).map { row ->
            val first = maxOf(w.from, line.getLineStart(row))
            val last = minOf(to, line.getLineEnd(row, visibleEnd = true).coerceAtLeast(1)) - 1
            val a = line.getBoundingBox(first)
            val b = line.getBoundingBox(last)
            val box = Rect(minOf(a.left, b.left), line.getLineTop(row), maxOf(a.right, b.right), line.getLineBottom(row))
            val rightToLeft = line.getBidiRunDirection(w.from) == ResolvedTextDirection.Rtl
            // The end of a line that is too long is not made of its own letters: it is cut out of the line.
            if (line.isLineEllipsized(row) || last < first) return@map WordPart(w, box, line, Offset.Zero, rightToLeft, clipped = true)
            val letters = measurer.measure(input.text.subSequence(first, last + 1), input.style, softWrap = false, maxLines = 1)
            WordPart(w, box, letters, Offset(box.left, line.getLineBaseline(row) - letters.firstBaseline), rightToLeft, clipped = false)
        }
    }
}

internal fun DrawScope.drawWords(parts: List<WordPart>, position: Long, light: LyricLight) {
    fun raised(part: WordPart) = if (EnergySaver.active) 0f else swell(position, part.word.start, part.word.end)
    val lift = 2.dp.toPx()
    fun DrawTransform.raise(part: WordPart, by: Float) {
        val scale = 1f + 0.05f * by
        translate(0f, -lift * by)
        scale(scale, scale, Offset(part.box.center.x, part.box.bottom))
    }
    // All behind the letters, those of the words around included.
    for (part in parts) {
        val by = raised(part)
        if (by > 0.05f) withTransform({ raise(part, by) }) { drawGlow(part.box, light.edge.copy(alpha = (0.2f * by).coerceIn(0f, 1f))) }
    }
    for (part in parts) {
        val progress = ((position - part.word.start).toFloat() / (part.word.end - part.word.start)).coerceIn(0f, 1f)
        val left = part.box.left - part.at.x
        val right = part.box.right - part.at.x
        val brush = when {
            progress <= 0f -> SolidColor(light.waiting)
            progress >= 1f -> SolidColor(light.sung)
            else -> {
                val soft = 0.18f
                val p = progress * (1 + soft) - soft / 2
                Brush.horizontalGradient(
                    0f to light.sung, (p - soft).coerceIn(0f, 1f) to light.sung, p.coerceIn(0f, 1f) to light.edge,
                    (p + soft / 2).coerceIn(0f, 1f) to light.waiting, 1f to light.waiting,
                    startX = if (part.rightToLeft) right else left, endX = if (part.rightToLeft) left else right,
                )
            }
        }
        withTransform({ raise(part, raised(part)) }) {
            if (part.clipped) clipRect(part.box.left, part.box.top, part.box.right, part.box.bottom) { drawText(part.letters, brush) }
            else drawText(part.letters, brush, part.at)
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
    val scale by animateFloatCalmly(if (current) LINE_SCALE else 1f, Springs.default())
    val alpha by animateFloatCalmly(
        when {
            distance == null || current || hovered || !focus -> 1f
            distance < 0 -> 0.55f
            else -> (1f - 0.13f * (distance - 1)).coerceAtLeast(0.45f)
        }, Springs.effects(),
    )
    val ink by animateColorCalmly(if (!timed || current || (distance ?: 1) < 0) light.sung else light.waiting, Springs.effects())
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
