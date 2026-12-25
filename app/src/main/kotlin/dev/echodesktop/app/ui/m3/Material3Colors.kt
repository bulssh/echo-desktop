package dev.echodesktop.app.ui.m3

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** Echo's own blue, the default colour of the Material 3 look. */
val EchoBlue = Color(0xFF1E9BFF)

// "Vibrant" schemes of the Material colour system (2025) for EchoBlue, with a cyan third colour.
private val Dark = darkColorScheme(
    primary = Color(0xFF6CB2FF),
    onPrimary = Color(0xFF003056),
    primaryContainer = Color(0xFF48A5FF),
    onPrimaryContainer = Color(0xFF002442),
    secondary = Color(0xFF659DFD),
    onSecondary = Color(0xFF001F48),
    secondaryContainer = Color(0xFF0A59B6),
    onSecondaryContainer = Color(0xFFF1F3FF),
    tertiary = Color(0xFF7FE9F7),
    onTertiary = Color(0xFF00363D),
    tertiaryContainer = Color(0xFF6FE3F5),
    onTertiaryContainer = Color(0xFF00323A),
    background = Color(0xFF000D27),
    onBackground = Color(0xFFDCE5FF),
    surface = Color(0xFF000D27),
    onSurface = Color(0xFFDCE5FF),
    surfaceVariant = Color(0xFF002453),
    onSurfaceVariant = Color(0xFF98ABD4),
    surfaceTint = Color(0xFF6CB2FF),
    inverseSurface = Color(0xFFF9F9FF),
    inverseOnSurface = Color(0xFF425579),
    outline = Color(0xFF63769C),
    outlineVariant = Color(0xFF35486B),
    surfaceBright = Color(0xFF002B5E),
    surfaceDim = Color(0xFF000D27),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF001330),
    surfaceContainer = Color(0xFF00193C),
    surfaceContainerHigh = Color(0xFF001E47),
    surfaceContainerHighest = Color(0xFF002453),
    error = Color(0xFFFF716C),
)

private val Light = lightColorScheme(
    primary = Color(0xFF005EA0),
    onPrimary = Color(0xFFEDF3FF),
    primaryContainer = Color(0xFF48A5FF),
    onPrimaryContainer = Color(0xFF002442),
    secondary = Color(0xFF0859B5),
    onSecondary = Color(0xFFEFF2FF),
    secondaryContainer = Color(0xFFBDD2FF),
    onSecondaryContainer = Color(0xFF004592),
    tertiary = Color(0xFF006875),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF8DEBF9),
    onTertiaryContainer = Color(0xFF00323A),
    background = Color(0xFFF5F6FF),
    onBackground = Color(0xFF1A2E50),
    surface = Color(0xFFF5F6FF),
    onSurface = Color(0xFF1A2E50),
    surfaceVariant = Color(0xFFCFDDFF),
    onSurfaceVariant = Color(0xFF495C80),
    surfaceTint = Color(0xFF005EA0),
    inverseSurface = Color(0xFF000D27),
    inverseOnSurface = Color(0xFF8A9DC5),
    outline = Color(0xFF64779D),
    outlineVariant = Color(0xFF9AADD6),
    surfaceBright = Color(0xFFF5F6FF),
    surfaceDim = Color(0xFFC2D5FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFECF0FF),
    surfaceContainer = Color(0xFFE0E8FF),
    surfaceContainerHigh = Color(0xFFD7E2FF),
    surfaceContainerHighest = Color(0xFFCFDDFF),
    error = Color(0xFFB31B25),
)

/** The scheme for this [seed]: the one of [EchoBlue], turned to the hue of the colour. Lightness, hence contrast, is kept. */
fun material3Colors(seed: Color, dark: Boolean, pureBlack: Boolean): ColorScheme {
    val base = if (dark) Dark else Light
    val scheme = if (seed == EchoBlue) base else base.turned(Hue.of(EchoBlue), Hue.of(seed))
    if (!dark || !pureBlack) return scheme
    return scheme.copy(
        background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
        surfaceContainer = lerp(scheme.surfaceContainer, Color.Black, 0.45f),
    )
}

/** Hue (radians) and strength of a colour, in a space where equal steps look equal. */
private class Hue(val angle: Float, val chroma: Float) {
    companion object {
        fun of(color: Color): Hue {
            val lab = color.convert(ColorSpaces.Oklab)
            return Hue(atan2(lab.blue, lab.green), hypot(lab.green, lab.blue))
        }
    }
}

private fun ColorScheme.turned(from: Hue, to: Hue): ColorScheme {
    val strength = (to.chroma / from.chroma).coerceIn(0f, 1.15f)
    fun Color.turn(): Color {
        val lab = convert(ColorSpaces.Oklab)
        val angle = atan2(lab.blue, lab.green) + to.angle - from.angle
        // Less vivid until a screen can show it, never lighter or darker.
        var chroma = hypot(lab.green, lab.blue) * strength
        repeat(40) {
            val rgb = oklabToSrgb(lab.red, chroma * cos(angle), chroma * sin(angle))
            if (rgb.all { it in -0.002f..1.002f }) return Color(rgb[0].coerceIn(0f, 1f), rgb[1].coerceIn(0f, 1f), rgb[2].coerceIn(0f, 1f))
            chroma *= 0.9f
        }
        return this
    }
    return copy(
        primary = primary.turn(),
        onPrimary = onPrimary.turn(),
        primaryContainer = primaryContainer.turn(),
        onPrimaryContainer = onPrimaryContainer.turn(),
        secondary = secondary.turn(),
        onSecondary = onSecondary.turn(),
        secondaryContainer = secondaryContainer.turn(),
        onSecondaryContainer = onSecondaryContainer.turn(),
        tertiary = tertiary.turn(),
        onTertiary = onTertiary.turn(),
        tertiaryContainer = tertiaryContainer.turn(),
        onTertiaryContainer = onTertiaryContainer.turn(),
        background = background.turn(),
        onBackground = onBackground.turn(),
        surface = surface.turn(),
        onSurface = onSurface.turn(),
        surfaceVariant = surfaceVariant.turn(),
        onSurfaceVariant = onSurfaceVariant.turn(),
        surfaceTint = surfaceTint.turn(),
        inverseSurface = inverseSurface.turn(),
        inverseOnSurface = inverseOnSurface.turn(),
        outline = outline.turn(),
        outlineVariant = outlineVariant.turn(),
        surfaceBright = surfaceBright.turn(),
        surfaceDim = surfaceDim.turn(),
        surfaceContainerLowest = surfaceContainerLowest.turn(),
        surfaceContainerLow = surfaceContainerLow.turn(),
        surfaceContainer = surfaceContainer.turn(),
        surfaceContainerHigh = surfaceContainerHigh.turn(),
        surfaceContainerHighest = surfaceContainerHighest.turn(),
    )
}

/** Red, green and blue, below 0 or above 1 for a colour that a screen cannot show. */
private fun oklabToSrgb(l: Float, a: Float, b: Float): FloatArray {
    val x = (l + 0.39633778f * a + 0.21580376f * b).pow(3)
    val y = (l - 0.10556135f * a - 0.06385417f * b).pow(3)
    val z = (l - 0.08948418f * a - 1.2914855f * b).pow(3)
    fun curve(v: Float) = if (v <= 0.0031308f) 12.92f * v else 1.055f * v.pow(1 / 2.4f) - 0.055f
    return floatArrayOf(
        curve(4.0767417f * x - 3.3077116f * y + 0.23096994f * z),
        curve(-1.268438f * x + 2.6097574f * y - 0.34131938f * z),
        curve(-0.0041960863f * x - 0.7034186f * y + 1.7076147f * z),
    )
}
