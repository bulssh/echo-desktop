package dev.echodesktop.app.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * False while the main window is minimized or hidden in the tray: decorative animations
 * (vinyl logo, waveform) stop so the app costs no CPU / GPU, and resume when it shows again.
 */
val LocalUiActive = staticCompositionLocalOf { true }

/** Frame interval of decorative animations: 30 fps is smooth for a slow vinyl and a level meter. */
const val DECOR_FRAME_MS = 33L

/**
 * Waits for the next tick of a clock shared by every decorative animation (vinyl, visualizer,
 * spinners). Aligned ticks change their state in the same window frame: with independent
 * timers, two animations at 30 fps made the whole window repaint up to 60 times a second.
 */
suspend fun awaitDecorFrame() {
    if (!PerfFlags.decorClock) return kotlinx.coroutines.delay(DECOR_FRAME_MS)
    val nowMs = System.nanoTime() / 1_000_000
    kotlinx.coroutines.delay(DECOR_FRAME_MS - nowMs % DECOR_FRAME_MS)
}
