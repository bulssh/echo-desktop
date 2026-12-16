package dev.echodesktop.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

enum class ThemeMode(val key: String) { System("system"), Light("light"), Dark("dark") }

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.System,
    val accent: Color = DEFAULT_ACCENT,
    val amoled: Boolean = false,
) {
    companion object {
        val DEFAULT_ACCENT = Color(0xFF7C4DFF)
    }
}

fun colorScheme(settings: ThemeSettings, systemDark: Boolean): ColorScheme {
    val dark = when (settings.mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val a = settings.accent
    return if (dark) {
        val bg = if (settings.amoled) Color.Black else lerp(Color(0xFF121212), a, 0.06f)
        darkColorScheme(
            primary = lerp(a, Color.White, 0.25f),
            onPrimary = Color.Black,
            primaryContainer = lerp(a, Color.Black, 0.45f),
            onPrimaryContainer = Color.White,
            secondary = lerp(a, Color.White, 0.45f),
            secondaryContainer = lerp(a, Color.Black, 0.6f),
            onSecondaryContainer = Color.White,
            background = bg,
            surface = bg,
            surfaceVariant = lerp(bg, a, 0.12f),
            surfaceContainer = lerp(bg, a, 0.08f),
            surfaceContainerHigh = lerp(bg, a, 0.14f),
        )
    } else {
        val bg = lerp(Color.White, a, 0.03f)
        lightColorScheme(
            primary = lerp(a, Color.Black, 0.1f),
            onPrimary = Color.White,
            primaryContainer = lerp(a, Color.White, 0.75f),
            onPrimaryContainer = Color.Black,
            secondary = lerp(a, Color.Black, 0.3f),
            secondaryContainer = lerp(a, Color.White, 0.8f),
            background = bg,
            surface = bg,
            surfaceVariant = lerp(bg, a, 0.1f),
            surfaceContainer = lerp(bg, a, 0.06f),
            surfaceContainerHigh = lerp(bg, a, 0.12f),
        )
    }
}

@Composable
fun EchoTheme(settings: ThemeSettings, systemDark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colorScheme(settings, systemDark), content = content)
}

/** Persists the theme choices in the application settings. */
class ThemeStore(private val store: dev.echodesktop.core.settings.KeyValueStore) {
    private val _settings = kotlinx.coroutines.flow.MutableStateFlow(load())
    val settings: kotlinx.coroutines.flow.StateFlow<ThemeSettings> = _settings

    private fun load() = ThemeSettings(
        mode = ThemeMode.entries.find { it.key == store.getString(KEY_MODE) } ?: ThemeMode.System,
        accent = store.getString(KEY_ACCENT)?.toLongOrNull(16)?.let { Color(it.toInt()) } ?: ThemeSettings.DEFAULT_ACCENT,
        amoled = store.getBoolean(KEY_AMOLED) ?: false,
    )

    fun setMode(mode: ThemeMode) { store.putString(KEY_MODE, mode.key); _settings.value = load() }
    fun setAccent(color: Color) {
        store.putString(KEY_ACCENT, Integer.toHexString(color.toArgb()))
        _settings.value = load()
    }
    fun setAmoled(enabled: Boolean) { store.putBoolean(KEY_AMOLED, enabled); _settings.value = load() }

    companion object {
        const val KEY_MODE = "theme"
        const val KEY_ACCENT = "accent_color"
        const val KEY_AMOLED = "amoled"
    }
}
