package dev.echodesktop.app.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Keyboard move on a slider: one arrow press, a big step (Page Up/Down, Shift+arrow), or an end. */
enum class SliderMove { Up, Down, BigUp, BigDown, Min, Max }

/**
 * New slider value after [move]. With [snap], the result lands on a whole number of [step]s from
 * the start of [range], so repeated presses never drift (0.1 + 0.05 + … stays on the grid).
 */
fun sliderStep(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    bigStep: Float,
    move: SliderMove,
    snap: Boolean = true,
): Float {
    val target = when (move) {
        SliderMove.Up -> value + step
        SliderMove.Down -> value - step
        SliderMove.BigUp -> value + bigStep
        SliderMove.BigDown -> value - bigStep
        SliderMove.Min -> return range.start
        SliderMove.Max -> return range.endInclusive
    }
    val snapped = if (snap && step > 0f) range.start + ((target - range.start) / step).roundToInt() * step else target
    return snapped.coerceIn(range.start, range.endInclusive)
}

/**
 * Makes any slider usable from the keyboard: Left/Down lower it by [step], Right/Up raise it,
 * Shift+arrow and Page Up/Down move by [bigStep], Home/End jump to the ends. Each press calls
 * [onChange] then [onFinished] (like a click). Clicking the slider gives it focus, so arrows work
 * right after a mouse change. A ring shows the slider reached with Tab, never the one that was clicked. Ctrl/Alt+arrows are left to the
 * window shortcuts (next track, volume, back/forward).
 *
 * [ownFocus] = false for sliders that already hold a focus target (Material `Slider`): the ring
 * then follows that inner target and no second Tab stop is added.
 */
fun Modifier.sliderKeys(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onChange: (Float) -> Unit,
    onFinished: (() -> Unit)? = null,
    bigStep: Float = step * 5,
    enabled: Boolean = true,
    snap: Boolean = true,
    ownFocus: Boolean = true,
): Modifier = composed {
    var reachedWithTab by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onFinished)
    val ring = MaterialTheme.colorScheme.primary
    var m = this
        .drawWithContent {
            drawContent()
            if (reachedWithTab && enabled) {
                val w = 1.5.dp.toPx()
                val r = 6.dp.toPx()
                drawRoundRect(ring, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(r, r), style = Stroke(w))
            }
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.type == PointerEventType.Press) {
                        reachedWithTab = false
                        runCatching { requester.requestFocus() }
                    }
                }
            }
        }
        .onFocusChanged { if (!it.hasFocus) reachedWithTab = false }
        .focusRequester(requester)
    if (ownFocus) m = m.focusable(enabled)
    m.onPreviewKeyEvent { e ->
        // Tab goes down on the element before, and comes up on this one.
        if (e.key == Key.Tab && e.type == KeyEventType.KeyUp) reachedWithTab = true
        if (!enabled || e.type != KeyEventType.KeyDown || e.isCtrlPressed || e.isAltPressed) return@onPreviewKeyEvent false
        val move = when (e.key) {
            Key.DirectionRight, Key.DirectionUp -> if (e.isShiftPressed) SliderMove.BigUp else SliderMove.Up
            Key.DirectionLeft, Key.DirectionDown -> if (e.isShiftPressed) SliderMove.BigDown else SliderMove.Down
            Key.PageUp -> SliderMove.BigUp
            Key.PageDown -> SliderMove.BigDown
            Key.MoveHome -> SliderMove.Min
            Key.MoveEnd -> SliderMove.Max
            else -> return@onPreviewKeyEvent false
        }
        val next = sliderStep(current, range, step, bigStep, move, snap)
        if (next != current) {
            change(next)
            finish?.invoke()
        }
        true
    }
}
