package androidx.compose.ui.input.pointer

import androidx.compose.ui.Modifier

/** Same as the one that Compose only has for the desktop: calls [onEvent] for the events of this [eventType]. */
fun Modifier.onPointerEvent(
    eventType: PointerEventType, pass: PointerEventPass = PointerEventPass.Main, onEvent: AwaitPointerEventScope.(event: PointerEvent) -> Unit,
): Modifier = pointerInput(eventType, pass, onEvent) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(pass)
            if (event.type == eventType) onEvent(event)
        }
    }
}
