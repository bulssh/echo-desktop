package dev.echodesktop.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformSpanStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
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
    companion object {
        val DEFAULT_ACCENT = Color(0xFFA7CBFF)
    }
}

/** Neutral dark palette of the interface (graphite surfaces, thin lines, one soft accent). */
object Tones {
    val Background = Color(0xFF101113)
    val Side = Color(0xFF151619)
    val Surface = Color(0xFF1C1E22)
    val SurfaceHover = Color(0xFF24262A)
    val Selected = Color(0xFF262A31)
    val Line = Color(0xFF2C2E33)
    val Field = Color(0xFF1A1C20)
    val FieldLine = Color(0xFF34363C)
    val PlayerBar = Color(0xFF17191C)
    val PlayerLine = Color(0xFF36383D)
    val Text = Color(0xFFF1F2F4)
    val Muted = Color(0xFFA5A9B0)
    val Green = Color(0xFF8BD5A7)
    val Amber = Color(0xFFF0C27B)
    val Red = Color(0xFFFFA5A5)
}

fun colorScheme(settings: ThemeSettings, systemDark: Boolean): ColorScheme {
    val dark = when (settings.mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark, ThemeMode.Glass -> true
    }
    val a = settings.accent
    if (settings.mode == ThemeMode.Glass) return glassScheme(a)
    return if (dark) {
        val bg = if (settings.amoled) Color.Black else Tones.Background
        val side = if (settings.amoled) Color.Black else Tones.Side
        darkColorScheme(
            primary = a,
            onPrimary = lerp(a, Color.Black, 0.85f),
            primaryContainer = Tones.Selected,
            onPrimaryContainer = Tones.Text,
            secondary = lerp(a, Color.White, 0.3f),
            onSecondary = lerp(a, Color.Black, 0.85f),
            secondaryContainer = lerp(Tones.Selected, a, 0.18f),
            onSecondaryContainer = Tones.Text,
            tertiary = Tones.Green,
            background = bg,
            onBackground = Tones.Text,
            surface = bg,
            onSurface = Tones.Text,
            surfaceVariant = Tones.Surface,
            onSurfaceVariant = Tones.Muted,
            surfaceContainerLowest = bg,
            surfaceContainerLow = side,
            surfaceContainer = Tones.Surface,
            surfaceContainerHigh = Tones.SurfaceHover,
            surfaceContainerHighest = Tones.Selected,
            outline = Tones.FieldLine,
            outlineVariant = Tones.Line,
            error = Tones.Red,
            inverseSurface = Color(0xFFE6EBF2),
            inverseOnSurface = Color(0xFF15181C),
        )
    } else {
        val bg = Color(0xFFF7F8FA)
        lightColorScheme(
            primary = lerp(a, Color.Black, 0.45f),
            onPrimary = Color.White,
            primaryContainer = lerp(a, Color.White, 0.7f),
            onPrimaryContainer = Color(0xFF15181C),
            secondary = lerp(a, Color.Black, 0.5f),
            secondaryContainer = lerp(a, Color.White, 0.8f),
            background = bg,
            surface = bg,
            surfaceVariant = Color(0xFFECEEF1),
            onSurfaceVariant = Color(0xFF5B6068),
            surfaceContainerLow = Color(0xFFEFF1F4),
            surfaceContainer = Color.White,
            surfaceContainerHigh = Color(0xFFE6E9ED),
            surfaceContainerHighest = Color(0xFFDDE3EC),
            outline = Color(0xFFC9CDD3),
            outlineVariant = Color(0xFFDDE0E4),
            inverseSurface = Color(0xFF1C1E22),
            inverseOnSurface = Color(0xFFF1F2F4),
        )
    }
}

/**
 * Sharp text: subpixel (ClearType-like) anti-aliasing, light hinting so glyph stems land on
 * whole pixels at 100–150 % scaling, and subpixel positioning so spacing stays even at any
 * scale. Skia's default on Windows is greyscale anti-aliasing, which looks soft.
 */
@OptIn(ExperimentalTextApi::class)
val SharpText = PlatformTextStyle(
    PlatformSpanStyle(),
    PlatformParagraphStyle(FontRasterizationSettings(FontSmoothing.SubpixelAntiAlias, FontHinting.Slight, true, false)),
)

/** Type scale of the mock-up: large tight titles, small dense body text. */
private val AppTypography = Typography().let { t ->
    fun TextStyle.with(size: Int, weight: Int, spacing: Float = 0f, line: Int? = null) = copy(
        fontSize = size.sp, fontWeight = FontWeight(weight), letterSpacing = spacing.sp,
        lineHeight = line?.sp ?: (size * 1.3f).sp, platformStyle = SharpText,
    )
    t.copy(
        displaySmall = t.displaySmall.with(34, 700, -1f),
        headlineLarge = t.headlineLarge.with(32, 700, -0.9f),
        headlineMedium = t.headlineMedium.with(29, 700, -0.9f),
        headlineSmall = t.headlineSmall.with(24, 700, -0.6f),
        titleLarge = t.titleLarge.with(20, 680, -0.4f),
        titleMedium = t.titleMedium.with(15, 620),
        titleSmall = t.titleSmall.with(13, 620),
        bodyLarge = t.bodyLarge.with(14, 400, line = 20),
        bodyMedium = t.bodyMedium.with(13, 400, line = 19),
        bodySmall = t.bodySmall.with(12, 400, line = 16),
        labelLarge = t.labelLarge.with(13, 600),
        labelMedium = t.labelMedium.with(12, 550),
        labelSmall = t.labelSmall.with(11, 600, 0.3f),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

@Composable
fun EchoTheme(settings: ThemeSettings, systemDark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colorScheme(settings, systemDark), typography = AppTypography, shapes = AppShapes) {
        // Right-click menus in the app's colours, with icons, instead of the default white box.
        val menu = androidx.compose.runtime.remember { dev.echodesktop.app.ui.components.EchoContextMenu() }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.LocalContextMenuRepresentation provides menu,
            androidx.compose.ui.platform.LocalLayoutDirection provides
                if (dev.echodesktop.app.i18n.I18n.isRightToLeft) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
            content = content,
        )
    }
}

/** Persists the theme choices in the application settings. */
class ThemeStore(private val store: dev.echodesktop.core.settings.KeyValueStore) {
    private val _settings = kotlinx.coroutines.flow.MutableStateFlow(load())
    val settings: kotlinx.coroutines.flow.StateFlow<ThemeSettings> = _settings

    private fun load() = ThemeSettings(
        mode = ThemeMode.entries.find { it.key == store.getString(KEY_MODE) } ?: ThemeMode.Glass,
        accent = (if (followsWindows) dev.echodesktop.platformwindows.WindowsAccent.read()?.let { Color(it) }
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

/**
 * "Liquid glass": the window shows a blurred, darkened copy of the current cover
 * ([GlassBackdrop]) and every surface is a translucent pane with a thin light edge, so the
 * colours of the music show through the whole interface. Dialogs and menus stay mostly
 * opaque for legibility.
 */
private fun glassScheme(a: Color): ColorScheme {
    val pane = Color.White.copy(alpha = 0.06f)
    return darkColorScheme(
        primary = a,
        onPrimary = lerp(a, Color.Black, 0.85f),
        primaryContainer = Color.White.copy(alpha = 0.16f),
        onPrimaryContainer = Tones.Text,
        secondary = lerp(a, Color.White, 0.3f),
        onSecondary = lerp(a, Color.Black, 0.85f),
        secondaryContainer = Color.White.copy(alpha = 0.14f),
        onSecondaryContainer = Tones.Text,
        tertiary = Tones.Green,
        background = Color.Transparent,
        onBackground = Tones.Text,
        surface = Color(0xE6181A1E),
        onSurface = Tones.Text,
        surfaceVariant = pane,
        onSurfaceVariant = Color(0xFFC3C7CE),
        surfaceContainerLowest = Color.Transparent,
        surfaceContainerLow = Color.Black.copy(alpha = 0.22f),
        // Menus (dropdowns, source picker) and boxes use this one: nearly opaque, or text overlaps.
        surfaceContainer = Color(0xEB1C1E22),
        surfaceContainerHigh = Color(0xF0202227),
        surfaceContainerHighest = Color.White.copy(alpha = 0.14f),
        outline = Color.White.copy(alpha = 0.22f),
        outlineVariant = Color.White.copy(alpha = 0.11f),
        error = Tones.Red,
        inverseSurface = Color(0xFFF1F3F6),
        inverseOnSurface = Color(0xFF15181C),
    )
}

/** Backdrop of the glass theme: the cover, very blurred and darkened, plus a soft top sheen. */
@Composable
fun GlassBackdrop(cover: dev.brahmkshatriya.echo.common.models.ImageHolder?, accent: Color) {
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(lerp(Tones.Background, accent, 0.18f))) {
        if (cover != null) {
            dev.echodesktop.app.ui.components.BlurredBackdrop(cover, androidx.compose.ui.Modifier.fillMaxSize(), alpha = 0.75f)
        }
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.62f))),
            ),
        )
    }
}
