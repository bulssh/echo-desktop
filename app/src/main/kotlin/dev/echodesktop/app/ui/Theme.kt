package dev.echodesktop.app.ui

import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.platform.systemAccent
import dev.echodesktop.app.platform.SystemText
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import dev.echodesktop.app.ui.m3.EchoBlue
import dev.echodesktop.app.ui.m3.Material3Typography
import dev.echodesktop.app.ui.m3.material3Colors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

enum class ThemeMode(val key: String) { System("system"), Light("light"), Dark("dark") }

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.Dark,
    val accent: Color = DEFAULT_ACCENT,
    val amoled: Boolean = false,
) {
    fun isDark(systemDark: Boolean) = when (mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

    companion object {
        val DEFAULT_ACCENT = Color(0xFFA7CBFF)
    }
}

/** Neutral colours of the interface, dark theme unless said otherwise. */
object Tones {
    val Background = Color(0xFF101113)
    val LightBackground = Color(0xFFF7F8FA)

    /** Menus and dialogs: opaque, or the text behind would show through. */
    val Menu = Color(0xFF24252B)
    val Green = Color(0xFF8BD5A7)
    val Amber = Color(0xFFF0C27B)
    val Red = Color(0xFFFFA5A5)
}

/**
 * Colours shared by every screen. Buttons, sliders and marks take the text colour; the accent is
 * kept for the switches ([LocalAccent]).
 */
/** Seed of the greys that a phone shows as long as no other colour is chosen. */
val NeutralSeed = Color(0xFF80807C)

/** A phone is often looked at in the dark: its light theme has no white page. */
private fun ColorScheme.softened(): ColorScheme {
    fun Color.lower() = lerp(this, Color.Black, 0.08f)
    return copy(
        background = background.lower(), surface = surface.lower(), surfaceBright = surfaceBright.lower(), surfaceContainerLowest = surfaceContainerLowest.lower(),
        surfaceContainerLow = surfaceContainerLow.lower(), surfaceContainer = surfaceContainer.lower(), surfaceContainerHigh = surfaceContainerHigh.lower(),
        surfaceContainerHighest = surfaceContainerHighest.lower(), secondaryContainer = lerp(secondaryContainer, Color.Black, 0.12f),
    )
}

fun colorScheme(settings: ThemeSettings, systemDark: Boolean): ColorScheme {
    val dark = settings.isDark(systemDark)
    return material3Colors(settings.accent.takeIf { it != ThemeSettings.DEFAULT_ACCENT } ?: if (IS_DESKTOP) EchoBlue else NeutralSeed, dark, settings.amoled).let { if (IS_DESKTOP || dark) it else it.softened() }
}

/** How the letters are drawn, see [SystemText]. */
val SharpText = SystemText

private val AppShapes get() = Shapes(
    // Menus.
    extraSmall = Corners.Pane,
    small = RoundedCornerShape(10.dp),
    medium = Corners.Pane,
    large = Corners.Pane,
    // Dialogs.
    extraLarge = Corners.Pane,
)

@Composable
fun EchoTheme(settings: ThemeSettings, systemDark: Boolean, content: @Composable () -> Unit) {
    LookTheme(remember(settings, systemDark) { colorScheme(settings, systemDark) }) {
        // Right-click menus in the app's colours, with icons, instead of the default white box.
        val menu = androidx.compose.runtime.remember { dev.echodesktop.app.ui.components.EchoContextMenu() }
        androidx.compose.runtime.CompositionLocalProvider(
            LocalAccent provides MaterialTheme.colorScheme.primary,
            androidx.compose.foundation.LocalContextMenuRepresentation provides menu,
            androidx.compose.ui.platform.LocalLayoutDirection provides
                if (dev.echodesktop.app.i18n.I18n.isRightToLeft) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
            content = content,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LookTheme(colors: ColorScheme, content: @Composable () -> Unit) {
    MaterialExpressiveTheme(colors, MotionScheme.expressive(), AppShapes, Material3Typography, content)
}

/** Persists the theme choices in the application settings. */
class ThemeStore(private val store: dev.echodesktop.core.settings.KeyValueStore) {
    private val _settings = kotlinx.coroutines.flow.MutableStateFlow(load())
    val settings: kotlinx.coroutines.flow.StateFlow<ThemeSettings> = _settings

    private fun load() = ThemeSettings(
        mode = ThemeMode.entries.find { it.key == store.getString(KEY_MODE) } ?: ThemeMode.Dark,
        accent = (if (followsWindows) systemAccent()?.let { Color(it) }
        else store.getString(KEY_ACCENT)?.toLongOrNull(16)?.let { Color(it.toInt()) }) ?: ThemeSettings.DEFAULT_ACCENT,
        amoled = store.getBoolean(KEY_AMOLED) ?: false,
    )

    /** The accent colour is the one of Windows, read at each start. */
    val followsWindows: Boolean get() = store.getString(KEY_ACCENT) == WINDOWS

    fun followWindows() {
        store.putString(KEY_ACCENT, WINDOWS)
        _settings.value = load()
    }

    /** Takes the values that are now in the settings, which were replaced as a whole. */
    fun reload() { _settings.value = load() }

    fun setMode(mode: ThemeMode) { store.putString(KEY_MODE, mode.key); _settings.value = load() }
    fun setAccent(color: Color) {
        store.putString(KEY_ACCENT, Integer.toHexString(color.toArgb()))
        _settings.value = load()
    }
    fun setAmoled(enabled: Boolean) { store.putBoolean(KEY_AMOLED, enabled); _settings.value = load() }

    companion object {
        const val KEY_MODE = "theme"
        const val KEY_ACCENT = "accent_color"
        private const val WINDOWS = "system"

        /** Colour typed as `#RRGGBB` (the `#` may be missing), or null. */
        fun parseColor(text: String): Color? =
            text.trim().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.let { Color(it or 0xFF000000.toInt()) }
        const val KEY_AMOLED = "amoled"
    }
}

