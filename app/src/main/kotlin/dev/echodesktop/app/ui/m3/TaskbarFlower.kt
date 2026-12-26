package dev.echodesktop.app.ui.m3

import dev.echodesktop.platformwindows.ProtocolRegistration
import dev.echodesktop.platformwindows.WindowsShortcuts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.Window
import java.io.File
import kotlin.math.abs

/** Taskbar icon of the Material 3 look: in the colour of the player, with a triangle that becomes a note while music plays. */
internal object TaskbarFlower {
    private const val MORPH_FRAMES = 6
    private const val MORPH_TICK_MS = 40L
    private const val ICON = "Material3-flower.ico"
    private const val OLD_ICON = "Material3.ico"

    /** How far the sign shown now is from the triangle (0) to the note (1). */
    private var sign = 0f

    /** The window opens with the icon in Echo's blue. */
    private var shown = FlowerColours.Echo

    private suspend fun show(window: Window, colours: FlowerColours) {
        // Slow, fast, slow: the shape does not start or stop abruptly.
        val shape = sign * sign * (3 - 2 * sign)
        window.iconImages = withContext(Dispatchers.Default) { FlowerArt.SIZES.map { FlowerArt.frame(it, shape, colours) } }
        shown = colours
    }

    /** Brings the icon to this state of the player, then stops: nothing turns, so nothing is redrawn meanwhile. */
    suspend fun follow(window: Window, playing: Boolean, colours: FlowerColours) {
        val target = if (playing) 1f else 0f
        if (colours != shown) show(window, colours)
        while (sign != target) {
            val step = 1f / MORPH_FRAMES
            sign = if (abs(target - sign) <= step) target else if (target > sign) sign + step else sign - step
            show(window, colours)
            delay(MORPH_TICK_MS)
        }
    }

    /** The shortcuts of the installed Echo show the icon of the look in use. */
    fun updateShortcuts(folder: File) {
        val launcher = ProtocolRegistration.launcher() ?: return
        // Another name than the first flower's: Windows keeps the picture of a file it already knows.
        val icon = File(folder, ICON)
        if (Look.material3) {
            if (!icon.isFile) icon.writeBytes(FlowerArt.iconFile())
        } else if (!icon.isFile) {
            return // The other look was never used.
        }
        val old = File(folder, OLD_ICON)
        if (old.isFile) {
            WindowsShortcuts.setIcon(launcher, old, use = false)
            old.delete()
        }
        WindowsShortcuts.setIcon(launcher, icon, use = Look.material3)
    }
}
