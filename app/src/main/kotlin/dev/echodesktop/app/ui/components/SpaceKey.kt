package dev.echodesktop.app.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Space plays and pauses, even just after a click: the clicked button keeps the focus and would
 * otherwise be pressed again. Once the user moves with Tab, Space goes to the focused button.
 */
class SpaceKey {
    private var movingWithTab = false

    /** Space is held down and was used here: its repeats and its release must not reach a button. */
    private var held = false

    val watchPointer: Modifier = Modifier.pointerInput(this) {
        awaitPointerEventScope {
            while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) onPointerPressed()
        }
    }

    fun onPointerPressed() { movingWithTab = false }

    /** Called before the focused element gets the key; true when the key stops here. */
    fun onKey(key: Key, type: KeyEventType, withModifier: Boolean, typing: Boolean, toggle: () -> Unit): Boolean {
        val down = type == KeyEventType.KeyDown
        if (key == Key.Tab && down) movingWithTab = true
        if (key != Key.Spacebar) return false
        if (held) {
            if (!down) held = false
            return true
        }
        if (!down || withModifier || typing || movingWithTab) return false
        held = true
        toggle()
        return true
    }
}
