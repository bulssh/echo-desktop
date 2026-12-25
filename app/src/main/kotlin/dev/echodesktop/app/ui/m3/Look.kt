package dev.echodesktop.app.ui.m3

import dev.echodesktop.core.settings.KeyValueStore
import java.io.File

/** The two independent looks of the application, each with its own icon. */
enum class AppStyle(val key: String, val label: String) {
    Light("light", "Light"),
    Material3("material3", "Material 3"),
}

/** The look in use: read once when Echo starts, a change applies at the next start. */
object Look {
    const val KEY = "app_style"

    /** `-Decho.style=material3` forces a look (layout pictures). */
    private val forced = System.getProperty("echo.style")?.let(::named)

    @Volatile
    var style: AppStyle = forced ?: AppStyle.Light
        private set

    val material3: Boolean get() = style == AppStyle.Material3

    private fun named(key: String?) = AppStyle.entries.find { it.key == key }

    /** The look chosen in the settings, maybe not the one in use yet. */
    fun chosen(store: KeyValueStore): AppStyle = named(store.getString(KEY)) ?: AppStyle.Light

    fun choose(store: KeyValueStore, style: AppStyle) = store.putString(KEY, style.key)

    /**
     * The look read from the [settings] file itself, for what starts before the settings are loaded:
     * the icon and the window. [load] follows.
     */
    fun peek(settings: File) {
        style = forced ?: runCatching { SAVED.find(settings.readText())?.groupValues?.get(1) }.getOrNull().let(::named) ?: AppStyle.Light
    }

    private val SAVED = Regex("\"$KEY\"\\s*:\\s*\"([a-z0-9]+)\"")

    /** To call before anything is drawn. */
    fun load(store: KeyValueStore) { style = forced ?: chosen(store) }
}
