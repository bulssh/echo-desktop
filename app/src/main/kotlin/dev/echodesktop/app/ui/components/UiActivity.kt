package dev.echodesktop.app.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * False while the main window is minimized or hidden in the tray: decorative animations
 * (vinyl logo, waveform) stop so the app costs no CPU / GPU, and resume when it shows again.
 */
val LocalUiActive = staticCompositionLocalOf { true }

/** Frame interval of decorative animations: 30 fps is smooth for a slow vinyl and a level meter. */
const val DECOR_FRAME_MS = 33L

