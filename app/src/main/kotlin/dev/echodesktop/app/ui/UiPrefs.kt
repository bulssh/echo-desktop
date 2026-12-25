package dev.echodesktop.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import dev.echodesktop.core.settings.KeyValueStore

/** Appearance options read by many screens (Android keys kept for settings import / export). */
data class UiPrefs(
    val scrollbar: Boolean = true,
    val bigCover: Boolean = false,
    val backgroundGradient: Boolean = true,
    val animations: Boolean = true,
    /** Shows the technical parts of Echo: resource monitor, diagnostics, folders. Hiding them changes none of their settings. */
    val developerMode: Boolean = false,
    /** CPU / memory figures in the top bar, details on click; only in developer mode. */
    val resourceMonitor: Boolean = false,
) {
    companion object {
        const val KEY_SCROLLBAR = "scroll_bar"
        const val KEY_BIG_COVER = "big_cover"
        const val KEY_BG_GRADIENT = "bg_gradient"
        const val KEY_DEVELOPER_MODE = "developer_mode"
        const val KEY_RESOURCE_MONITOR = "resource_monitor"

        fun developerMode(store: KeyValueStore): Boolean = store.getBoolean(KEY_DEVELOPER_MODE) ?: false

        fun read(store: KeyValueStore) = UiPrefs(
            scrollbar = store.getBoolean(KEY_SCROLLBAR) ?: true,
            bigCover = store.getBoolean(KEY_BIG_COVER) ?: false,
            backgroundGradient = store.getBoolean(KEY_BG_GRADIENT) ?: true,
            animations = store.getBoolean(KEY_ANIMATIONS) ?: true,
            developerMode = developerMode(store),
            resourceMonitor = developerMode(store) && store.getBoolean(KEY_RESOURCE_MONITOR) ?: true,
        )
    }
}

val LocalUiPrefs = staticCompositionLocalOf { UiPrefs() }
