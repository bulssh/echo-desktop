package dev.echodesktop.app.ui

import dev.echodesktop.core.settings.KeyValueStore

/** What the top bar of a phone becomes when the page scrolls under it. */
enum class TopBarStyle(val key: String, val label: String) {
    Two("two", "Two bubbles"), Each("each", "One bubble per button"), Capsule("capsule", "One capsule"), Fade("fade", "No bubble, faded");

    companion object {
        const val KEY = "top_bar_style"
        fun read(store: KeyValueStore): TopBarStyle = store.getString(KEY).let { key -> entries.find { it.key == key } } ?: Two
    }
}
