package androidx.compose.foundation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback

// Compose only has these for the desktop, where the right button opens them. The names are the same here, so that the
// screens are shared as they are: a long press opens the menu.

open class ContextMenuItem(val label: String, val onClick: () -> Unit)

class ContextMenuState {
    var isOpen by mutableStateOf(false)
}

/** Draws the open menu. */
interface ContextMenuRepresentation {
    @Composable
    fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>)
}

val LocalContextMenuRepresentation = staticCompositionLocalOf<ContextMenuRepresentation?> { null }

/** Opens the menu of [items] after a long press on [content], whose own click is then cancelled. */
@Composable
fun ContextMenuArea(items: () -> List<ContextMenuItem>, state: ContextMenuState = remember { ContextMenuState() }, enabled: Boolean = true, content: @Composable () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(items)
    Box(
        Modifier.pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val held = try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            // Lifted, moved, or taken by a list that scrolls or a handle that is dragged.
                            if (!change.pressed || (change.previousPressed && change.isConsumed) || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                        }
                        false
                    }
                } catch (_: PointerEventTimeoutCancellationException) {
                    true
                }
                if (!held || latest().isEmpty()) return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                state.isOpen = true
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        },
        propagateMinConstraints = true,
    ) { content() }
    if (state.isOpen) LocalContextMenuRepresentation.current?.Representation(state, items)
}
