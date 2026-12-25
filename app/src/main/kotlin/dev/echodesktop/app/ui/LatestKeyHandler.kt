package dev.echodesktop.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.key.KeyEvent

/**
 * A window keeps for good the key handler it was created with. The main window is created while the
 * services are still being built: handed over directly, its handler would never see them.
 */
@Composable
fun latestKeyHandler(handler: (KeyEvent) -> Boolean): (KeyEvent) -> Boolean {
    val latest by rememberUpdatedState(handler)
    return remember { { event -> latest(event) } }
}
