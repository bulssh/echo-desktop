package dev.echodesktop.app.platform

import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.SurfaceView
import android.view.ViewConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.app.playback.Media3Engine
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.core.playback.PlayerController
import java.io.File
import kotlin.math.roundToInt

fun screenRate(): Int? =
    EchoApplication.instance.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate?.roundToInt()

fun doubleClickMillis(): Int = ViewConfiguration.getDoubleTapTimeout()

/** Colour that the system takes from the wallpaper (Material You). */
fun systemAccent(): Int? = if (hasSystemAccent) EchoApplication.instance.getColor(android.R.color.system_accent1_400) else null

val hasSystemAccent: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

const val SYSTEM_ACCENT_LABEL = "Wallpaper color"

/** Android reads its fonts from files. */
fun bundledFont(name: String, weight: FontWeight): Font {
    val folder = File(EchoApplication.instance.codeCacheDir, "fonts").apply { mkdirs() }
    val file = File(folder, "$name.ttf")
    val bytes = Look::class.java.getResourceAsStream("/material3/$name.ttf")!!.use { it.readBytes() }
    if (file.length() != bytes.size.toLong()) file.writeBytes(bytes)
    return Font(file, weight)
}

/** The lines are as high as on the desktop. */
@Suppress("DEPRECATION")
val SystemText = PlatformTextStyle(includeFontPadding = false)

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun VideoSurface(player: PlayerController, modifier: Modifier) = AndroidView(
    factory = { SurfaceView(it).also { view -> Media3Engine.current?.show(view) } },
    modifier = modifier,
    onRelease = { Media3Engine.current?.hide(it) },
)
