package dev.echodesktop.app.ui

import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.delay

/** Puts a window on the whole screen, then back as it was. */
class WholeScreen(private val state: WindowState) {
    /** Placement to come back to; null when the window is not on the whole screen. */
    private var before: WindowPlacement? = null

    fun enter() {
        if (before == null) before = state.placement
        state.placement = WindowPlacement.Fullscreen
    }

    /**
     * Compose only leaves the whole screen for a floating window: asked for a maximized one, it kept
     * the window without a border over the taskbar. So it floats for a moment before being maximized.
     */
    suspend fun leave() {
        val target = before ?: return
        state.placement = WindowPlacement.Floating
        if (target == WindowPlacement.Maximized) {
            delay(SETTLE_MS)
            state.placement = WindowPlacement.Maximized
        }
        before = null
    }

    private companion object {
        /** Time for Windows to apply and report the first change, which would otherwise undo the second. */
        const val SETTLE_MS = 120L
    }
}
