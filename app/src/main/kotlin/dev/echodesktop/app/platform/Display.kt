package dev.echodesktop.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformSpanStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import dev.echodesktop.core.playback.PlayerController
import java.awt.GraphicsEnvironment
import java.awt.Toolkit

/** Highest number of pictures per second of the screens; null when it cannot be known. */
fun screenRate(): Int? = if (GraphicsEnvironment.isHeadless()) null else runCatching {
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.maxOf { it.displayMode.refreshRate }
}.getOrNull()

/** Double-click speed set in the system's mouse settings (Windows), or its usual default. */
fun doubleClickMillis(): Int =
    runCatching { Toolkit.getDefaultToolkit().getDesktopProperty("awt.multiClickInterval") as? Int }.getOrNull() ?: 500

/** Accent colour of the system (ARGB); null when it has none. */
fun systemAccent(): Int? = dev.echodesktop.platformwindows.WindowsAccent.read()

/** Whether the accent colour of the system can be followed. */
val hasSystemAccent: Boolean get() = dev.echodesktop.platformwindows.WindowsPlatform.isWindows

/** Name of the choice that follows [systemAccent]. */
const val SYSTEM_ACCENT_LABEL = "Windows color"

/** A font of the resources of the application. */
fun bundledFont(name: String, weight: FontWeight): Font =
    androidx.compose.ui.text.platform.Font("material3-$name", PlatformTextStyle::class.java.getResourceAsStream("/material3/$name.ttf")!!.use { it.readBytes() }, weight)

/**
 * Sharp text: subpixel (ClearType-like) anti-aliasing, light hinting so glyph stems land on
 * whole pixels at 100–150 % scaling, and subpixel positioning so spacing stays even at any
 * scale. Skia's default on Windows is greyscale anti-aliasing, which looks soft.
 */
@OptIn(ExperimentalTextApi::class)
val SystemText = PlatformTextStyle(
    PlatformSpanStyle(),
    PlatformParagraphStyle(FontRasterizationSettings(FontSmoothing.SubpixelAntiAlias, FontHinting.Slight, true, false)),
)

/** Canvas whose native window is lent to the media engine while it exists. */
private class VideoCanvas(private val player: PlayerController) : java.awt.Canvas() {
    init { background = java.awt.Color.BLACK }

    override fun addNotify() {
        super.addNotify()
        runCatching { player.setVideoWindow(com.sun.jna.Native.getComponentID(this)) }
    }

    override fun removeNotify() {
        // Detach before the window is destroyed.
        runCatching { player.setVideoWindow(null) }
        super.removeNotify()
    }
}

/** Video of the current stream, drawn by libmpv in a native child window. */
@Composable
internal fun VideoSurface(player: PlayerController, modifier: Modifier) {
    SwingPanel(factory = { VideoCanvas(player) }, modifier = modifier)
}
