package dev.echodesktop.app.ui.m3

import dev.echodesktop.app.platform.ChosenIcon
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

    /** The names of the icon files of Echo, past ones included. */
    private val ICONS = Regex("(Material3|Material3-flower|${ChosenIcon.ICON_PREFIX}.+)\\.ico")

    /** How far the sign shown now is from the triangle (0) to the note (1). */
    private var sign = 0f

    private var shown: FlowerColours? = null

    /** The choice [shown] was for: the window takes the still icon of a new one by itself. */
    private var shownFor: ChosenIcon? = null

    private suspend fun show(window: Window, colours: FlowerColours) {
        // Slow, fast, slow: the shape does not start or stop abruptly.
        val shape = sign * sign * (3 - 2 * sign)
        window.iconImages = withContext(Dispatchers.Default) { FlowerArt.SIZES.map { FlowerArt.frame(it, shape, colours) } }
        shown = colours
    }

    /** Brings the icon to this state of the player, then stops: nothing turns, so nothing is redrawn meanwhile. */
    suspend fun follow(window: Window, playing: Boolean, colours: FlowerColours, choice: ChosenIcon?) {
        val target = if (playing) 1f else 0f
        if (colours != shown || choice !== shownFor) show(window, colours)
        shownFor = choice
        while (sign != target) {
            val step = 1f / MORPH_FRAMES
            sign = if (abs(target - sign) <= step) target else if (target > sign) sign + step else sign - step
            show(window, colours)
            delay(MORPH_TICK_MS)
        }
    }

    /** The picture of the user, which does not move. */
    fun show(window: Window, own: ChosenIcon.Own) {
        window.iconImages = own.taskbar
        shown = null
        shownFor = own
    }

    /** The shortcuts of the installed Echo show the icon chosen, or the one of the look in use. */
    @Synchronized
    fun updateShortcuts(folder: File) {
        val launcher = ProtocolRegistration.launcher() ?: return
        val chosen = ChosenIcon.state.value
        // The icon of the program itself is the one of the other look.
        val wanted = chosen?.file ?: ICON.takeIf { Look.material3 }
        // Another name for each picture: Windows keeps the one of a file it already knows.
        val others = folder.listFiles { f -> ICONS.matches(f.name) && f.name != wanted }.orEmpty()
        if (wanted != null) {
            val icon = File(folder, wanted)
            if (!icon.isFile) icon.writeBytes(chosen?.let { FlowerArt.iconFile(it::picture) } ?: FlowerArt.iconFile())
            WindowsShortcuts.setIcon(launcher, icon, use = true)
        } else {
            others.forEach { WindowsShortcuts.setIcon(launcher, it, use = false) }
        }
        others.forEach { it.delete() }
    }
}
