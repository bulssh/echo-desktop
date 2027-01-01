package dev.echodesktop.app.platform

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.EchoActivity
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.app.R
import dev.echodesktop.app.ui.m3.IconChoice
import dev.echodesktop.app.ui.m3.IconShade
import java.io.File

// Android only shows icons that are in the application: one entry of the list of apps for each shade (AndroidManifest.xml),
// and only the chosen one is enabled. A picture of the user can only be the icon of a shortcut on the home screen.

/** The pictures that can become an icon: a phone gives names without an extension, so the picture itself is checked. */
val ICON_FORMATS = emptySet<String>()

private val app get() = EchoApplication.instance

private fun entry(shade: IconShade) =
    ComponentName(app.packageName, if (shade == IconShade.Blue) "dev.echodesktop.app.MainActivity" else "dev.echodesktop.app.icon.${shade.name}")

private fun enabled(shade: IconShade) = when (app.packageManager.getComponentEnabledSetting(entry(shade))) {
    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> shade == IconShade.Blue
    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
    else -> false
}

/** Asked to Android, which keeps it: the settings can come from another phone. */
@Suppress("UNUSED_PARAMETER")
fun iconChoice(container: AppContainer): String = (IconShade.entries.firstOrNull(::enabled) ?: IconShade.Blue).key

fun chooseIcon(container: AppContainer, key: String) {
    val wanted = if (key == IconChoice.OWN) return pinOwn(container) else IconShade.of(key) ?: return
    val packages = app.packageManager
    // The new one first: an application without any entry would leave the home screen.
    val order = listOf(wanted) + IconShade.entries.filter { it != wanted && enabled(it) }
    fun state(shade: IconShade) = if (shade == wanted) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packages.setComponentEnabledSettings(order.map { PackageManager.ComponentEnabledSetting(entry(it), state(it), PackageManager.DONT_KILL_APP) })
    } else {
        order.forEach { packages.setComponentEnabledSetting(entry(it), state(it), PackageManager.DONT_KILL_APP) }
    }
    container.settings.app.putString(IconChoice.KEY, key)
}

private fun ownFile(container: AppContainer) = File(container.paths.settings, "icon-own.png")

/** Keeps the centre square of the picture [source], then puts it on the home screen. */
fun chooseOwnIcon(container: AppContainer, source: File) {
    val image = decodePicture(source)?.bitmap ?: error("This file is not a readable image")
    val edge = minOf(image.width, image.height)
    val x = (image.width - edge) / 2
    val y = (image.height - edge) / 2
    val square = createBitmap(OWN_SIDE, OWN_SIDE)
    Canvas(square).drawBitmap(image, Rect(x, y, x + edge, y + edge), Rect(0, 0, OWN_SIDE, OWN_SIDE), smooth)
    square.setHasAlpha(image.hasAlpha())
    ownFile(container).outputStream().use { check(square.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Cannot encode the image" } }
    // The settings show the new picture.
    container.settings.app.putString(KEY_OWN, System.currentTimeMillis().toString())
    pinOwn(container)
}

fun ownIcon(container: AppContainer): ImageBitmap? = ownFile(container).takeIf { it.isFile }?.let(::decodePicture)?.bitmap?.asImageBitmap()

val canUseOwnIcon: Boolean get() = ShortcutManagerCompat.isRequestPinShortcutSupported(app)

/** Android asks the user where to put it; a shortcut that is already on the home screen only changes its picture. */
private fun pinOwn(container: AppContainer) {
    val picture = ownFile(container).takeIf { it.isFile }?.let(::decodePicture)?.bitmap ?: error("This file is not a readable image")
    val shortcut = ShortcutInfoCompat.Builder(app, SHORTCUT)
        .setShortLabel(app.getString(R.string.app_name))
        .setIcon(IconCompat.createWithAdaptiveBitmap(adaptive(picture)))
        .setIntent(Intent(app, EchoActivity::class.java).setAction(Intent.ACTION_MAIN))
        .build()
    val there = ShortcutManagerCompat.getShortcuts(app, ShortcutManagerCompat.FLAG_MATCH_PINNED).any { it.id == SHORTCUT }
    if (there) ShortcutManagerCompat.updateShortcuts(app, listOf(shortcut)) else ShortcutManagerCompat.requestPinShortcut(app, shortcut, null)
}

/** The launcher cuts its own shape in the middle two thirds: the picture fills them, and what is around only shows when the icon moves. */
private fun adaptive(picture: Bitmap): Bitmap {
    val out = createBitmap(ADAPTIVE_SIDE, ADAPTIVE_SIDE)
    val canvas = Canvas(out)
    fun draw(share: Float) {
        val margin = (ADAPTIVE_SIDE * (1 - share) / 2).toInt()
        canvas.drawBitmap(picture, null, Rect(margin, margin, ADAPTIVE_SIDE - margin, ADAPTIVE_SIDE - margin), smooth)
    }
    if (picture.hasAlpha()) {
        canvas.drawColor(Color.WHITE)
        draw(LOGO_SHARE)
    } else {
        draw(1f)
        draw(SEEN_SHARE)
    }
    return out
}

private val smooth get() = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
private const val SHORTCUT = "own-icon"
private const val KEY_OWN = "app_icon_own"
private const val OWN_SIDE = 432
private const val ADAPTIVE_SIDE = 432
private const val SEEN_SHARE = 2f / 3

/** A logo with a transparent background stays whole in a round icon. */
private const val LOGO_SHARE = 0.46f
