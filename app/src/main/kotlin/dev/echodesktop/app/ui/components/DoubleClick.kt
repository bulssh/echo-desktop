package dev.echodesktop.app.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.awt.Toolkit

/**
 * Calls [action] on a double-click. Unlike `detectTapGestures`, no event is consumed, so a press
 * here still starts a drag of the window around it (mini player).
 */
fun Modifier.onDoubleClick(enabled: Boolean = true, action: () -> Unit): Modifier = composed {
    val latest by rememberUpdatedState(action)
    pointerInput(enabled) {
        if (!enabled) return@pointerInput
        val interval = doubleClickMillis()
        val slop = 6.dp.toPx()
        awaitPointerEventScope {
            var firstTime: Long? = null
            var firstAt = Offset.Zero
            var second = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.first()
                when (event.type) {
                    PointerEventType.Press -> {
                        val previous = firstTime
                        second = event.buttons.isPrimaryPressed && previous != null &&
                            change.uptimeMillis - previous <= interval && (change.position - firstAt).getDistance() <= slop
                        firstTime = change.uptimeMillis.takeIf { event.buttons.isPrimaryPressed && !second }
                        firstAt = change.position
                    }
                    // On release: the window under the pointer may close or lose focus right after.
                    PointerEventType.Release -> if (second) {
                        second = false
                        latest()
                    }
                }
            }
        }
    }
}

/** Double-click speed set in the system's mouse settings (Windows), or its usual default. */
private fun doubleClickMillis(): Int =
    runCatching { Toolkit.getDefaultToolkit().getDesktopProperty("awt.multiClickInterval") as? Int }.getOrNull() ?: 500
