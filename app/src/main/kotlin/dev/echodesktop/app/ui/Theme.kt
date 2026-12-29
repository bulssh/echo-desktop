package dev.echodesktop.app.ui

import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.platform.systemAccent
import dev.echodesktop.app.platform.SystemText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.echodesktop.app.ui.components.BlurredBackdrop
import dev.echodesktop.app.ui.components.BlurredCovers
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import dev.echodesktop.app.ui.m3.EchoBlue
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.Material3Typography
import dev.echodesktop.app.ui.m3.material3Colors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

enum class ThemeMode(val key: String) { System("system"), Light("light"), Dark("dark"), Glass("glass") }

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.Glass,
    val accent: Color = DEFAULT_ACCENT,
    val amoled: Boolean = false,
) {
    fun isDark(systemDark: Boolean) = when (mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark, ThemeMode.Glass -> true
    }

    /** The blurred cover behind every page; the dark theme keeps a plain background. */
    val showsCover: Boolean get() = mode != ThemeMode.Dark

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
    val Ink = Color(0xFF15181C)
    val Green = Color(0xFF8BD5A7)
    val Amber = Color(0xFFF0C27B)
    val Red = Color(0xFFFFA5A5)
}

/**
 * Colours shared by every screen. Buttons, sliders and marks take the text colour; the accent is
 * kept for the switches ([LocalAccent]). Boxes are light washes ([pane], [hover], [selected]) over
 * the window's background: the blurred cover ([CoverBackdrop]), or a plain colour with [ThemeMode.Dark].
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
    if (Look.material3) return material3Colors(settings.accent.takeIf { it != ThemeSettings.DEFAULT_ACCENT } ?: if (IS_DESKTOP) EchoBlue else NeutralSeed, dark, settings.amoled).let { if (IS_DESKTOP || dark) it else it.softened() }
    val text = if (dark) Color.White else Tones.Ink
    val inverse = if (dark) Tones.Ink else Color.White
    val muted = if (dark) Color.White.copy(alpha = 0.8f) else Color(0xFF4A4F57)
    val menu = if (dark) Tones.Menu else Color.White
    val background = when {
        settings.showsCover -> Color.Transparent
        settings.amoled -> Color.Black
        else -> Tones.Background
    }
    fun wash(onDark: Float, onLight: Float) = text.copy(alpha = if (dark) onDark else onLight)
    val chosen = wash(0.16f, 0.12f)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = text,
        onPrimary = inverse,
        primaryContainer = chosen,
        onPrimaryContainer = text,
        secondary = text,
        onSecondary = inverse,
        secondaryContainer = chosen,
        onSecondaryContainer = text,
        tertiary = if (dark) Tones.Green else Color(0xFF1F7A45),
        background = background,
        onBackground = text,
        surface = menu,
        onSurface = text,
        surfaceVariant = wash(0.08f, 0.06f),
        onSurfaceVariant = muted,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = menu,
        surfaceContainerLow = menu,
        surfaceContainer = menu,
        surfaceContainerHigh = menu,
        surfaceContainerHighest = chosen,
        outline = wash(0.3f, 0.25f),
        outlineVariant = wash(0.12f, 0.1f),
        error = if (dark) Tones.Red else Color(0xFFB3261E),
        inverseSurface = text,
        inverseOnSurface = inverse,
    )
}

/** How the letters are drawn, see [SystemText]. */
val SharpText = SystemText

/** The five sizes of [TextSize], on every style of the Material components. */
private val AppTypography = Typography().let { t ->
    fun TextStyle.with(size: TextUnit, weight: Int, line: Int) =
        copy(fontSize = size, fontWeight = FontWeight(weight), letterSpacing = 0.sp, lineHeight = line.sp, platformStyle = SharpText)
    val page = t.headlineLarge.with(TextSize.Page, 700, 38)
    val section = t.titleLarge.with(TextSize.Section, 700, 26)
    val title = t.titleSmall.with(TextSize.Body, 600, 20)
    val body = t.bodyLarge.with(TextSize.Body, 400, 20)
    val detail = t.bodySmall.with(TextSize.Detail, 400, 18)
    val small = t.labelSmall.with(TextSize.Small, 400, 16)
    t.copy(
        displayLarge = page, displayMedium = page, displaySmall = page,
        headlineLarge = page, headlineMedium = page, headlineSmall = section,
        titleLarge = section, titleMedium = title, titleSmall = title,
        bodyLarge = body, bodyMedium = body, bodySmall = detail,
        labelLarge = title, labelMedium = small, labelSmall = small,
    )
}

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
            LocalAccent provides if (Look.material3) MaterialTheme.colorScheme.primary else if (settings.isDark(systemDark)) settings.accent else lerp(settings.accent, Color.Black, 0.45f),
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
    if (Look.material3) MaterialExpressiveTheme(colors, MotionScheme.expressive(), AppShapes, Material3Typography, content)
    else MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = AppShapes, content = content)
}

/** Persists the theme choices in the application settings. */
class ThemeStore(private val store: dev.echodesktop.core.settings.KeyValueStore) {
    private val _settings = kotlinx.coroutines.flow.MutableStateFlow(load())
    val settings: kotlinx.coroutines.flow.StateFlow<ThemeSettings> = _settings

    private fun load() = ThemeSettings(
        mode = ThemeMode.entries.find { it.key == store.getString(KEY_MODE) } ?: ThemeMode.Glass,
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

/** How much more the veil hides a cover of this average [luminance] that would come too close to the text. */
internal fun extraVeil(luminance: Float, dark: Boolean): Float =
    if (dark) ((luminance - 0.22f) * 0.4f).coerceIn(0f, 0.2f) else ((0.35f - luminance) * 0.25f).coerceIn(0f, 0.08f)

/**
 * Background of the window and of the mini player: the current cover, very blurred, under a dark
 * veil (a light one in the light theme) that thickens towards the bottom right; even without [gradient].
 */
@Composable
fun CoverBackdrop(cover: ImageHolder?, gradient: Boolean = true) {
    if (Look.material3) return Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer))
    val dark = MaterialTheme.colorScheme.isDark
    val tone = if (dark) Color(0xFF0C0C10) else Color(0xFFFAFAFC)
    var luminance by remember { mutableFloatStateOf(0.3f) }
    LaunchedEffect(cover) { luminance = BlurredCovers.luminance(cover) ?: 0.3f }
    val veil = remember(dark, gradient, luminance) {
        val steps = if (dark) listOf(0.58f, 0.74f, 0.88f) else listOf(0.74f, 0.84f, 0.93f)
        val more = extraVeil(luminance, dark)
        Brush.linearGradient((if (gradient) steps else List(2) { steps[1] }).map { tone.copy(alpha = (it + more).coerceAtMost(0.95f)) })
    }
    Box(Modifier.fillMaxSize().background(lerp(if (dark) Tones.Background else Tones.LightBackground, LocalAccent.current, 0.25f))) {
        BlurredBackdrop(cover, Modifier.fillMaxSize(), saturation = 1.25f)
        Box(Modifier.fillMaxSize().background(veil))
    }
}
