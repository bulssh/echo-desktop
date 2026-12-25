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
 * Waits for the next multiple of [periodMs], the same moment for every animation. Each change repaints the
 * whole window: animations that all change together cost one frame, with their own delays they cost one each.
 */
suspend fun nextBeat(periodMs: Long = DECOR_FRAME_MS) = kotlinx.coroutines.delay(untilBeat(System.nanoTime() / 1_000_000, periodMs))

/** From 1 to [periodMs], never 0. */
internal fun untilBeat(nowMs: Long, periodMs: Long): Long = periodMs - Math.floorMod(nowMs, periodMs)
