package dev.echodesktop.app.ui.m3

import dev.echodesktop.app.ui.components.VinylSpin
import dev.echodesktop.platformwindows.ProtocolRegistration
import dev.echodesktop.platformwindows.WindowsShortcuts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.Image
import java.awt.Window
import java.io.File
import kotlin.math.abs

/** Taskbar icon of the Material 3 look: petals that turn, and a triangle that becomes a note while music plays. */
internal object TaskbarFlower {
    private const val STEP = 5f
    private const val TICK_MS = 75L
    private const val MORPH_FRAMES = 6
    private const val MORPH_TICK_MS = 40L

    /** How far the sign shown now is from the triangle (0) to the note (1). */
    private var sign = 0f
    private var angle = 0f
    @Volatile private var turningFrames: List<List<Image>>? = null

    private suspend fun picture(angle: Float, sign: Float): List<Image> =
        withContext(Dispatchers.Default) { FlowerArt.SIZES.map { FlowerArt.frame(it, angle, sign) } }

    /** Follows the player until cancelled. [turning] is false in energy saver mode: the sign alone changes. */
    suspend fun follow(window: Window, playing: Boolean, turning: Boolean) {
        val target = if (playing) 1f else 0f
        while (sign != target) {
            val step = 1f / MORPH_FRAMES
            sign = if (abs(target - sign) <= step) target else if (target > sign) sign + step else sign - step
            // Slow, fast, slow: the shape does not start or stop abruptly.
            window.iconImages = picture(angle, sign * sign * (3 - 2 * sign))
            delay(MORPH_TICK_MS)
        }
        if (!turning) return
        val frames = turningFrames ?: List((FlowerArt.PERIOD / STEP).toInt()) { picture(it * STEP, 1f) }.also { turningFrames = it }
        var shown = -1
        while (true) {
            val step = (VinylSpin.turned() * FlowerArt.SPEED % FlowerArt.PERIOD / STEP).toInt() % frames.size
            if (step != shown) { window.iconImages = frames[step]; shown = step; angle = step * STEP }
            delay(TICK_MS)
        }
    }

    /** The shortcuts of the installed Echo show the icon of the look in use. */
    fun updateShortcuts(folder: File) {
        val launcher = ProtocolRegistration.launcher() ?: return
        val icon = File(folder, "Material3.ico")
        if (Look.material3) {
            if (!icon.isFile) icon.writeBytes(FlowerArt.iconFile())
        } else if (!icon.isFile) {
            return // The other look was never used.
        }
        WindowsShortcuts.setIcon(launcher, icon, use = Look.material3)
    }
}
