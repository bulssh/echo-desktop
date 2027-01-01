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
import kotlin.math.roundToInt

/** Taskbar icon of the Material 3 look: in the colour of the player, with a triangle that becomes a note while music plays. */
internal object TaskbarFlower {
    private const val MORPH_FRAMES = 6
    private const val MORPH_TICK_MS = 40L
    private const val ICON = "Material3-flower.ico"
    private const val PLAYER_PREFIX = "${ChosenIcon.ICON_PREFIX}player-"
    private const val SETTLED_MS = 1500L
    private const val NEAR = 17

    /** The names of the icon files of Echo, past ones included. */
    private val ICONS = Regex("(Material3|Material3-flower|${ChosenIcon.ICON_PREFIX}.+)\\.ico")

    /** How far the sign shown now is from the triangle (0) to the note (1). */
    private var sign = 0f

    private var shown: FlowerColours? = null

    /** The colours of the player, for the shortcuts when no icon is chosen; null until they are known. */
    @Volatile private var player: FlowerColours? = null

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

    /**
     * The shortcuts take the colours of the player too: the taskbar button of a pinned program shows the picture of
     * its shortcut, never the one of the window. Cancelled by the next colours, so a skipped track changes nothing.
     */
    suspend fun followShortcuts(folder: File, colours: FlowerColours) {
        player = colours
        if (ChosenIcon.state.value != null) return
        delay(SETTLED_MS)
        withContext(Dispatchers.IO) { updateShortcuts(folder) }
    }

    /** One name for colours that look the same: Windows keeps each picture it has shown. */
    internal fun fileOf(colours: FlowerColours): String {
        fun near(part: Float) = (part * 255 / NEAR).roundToInt() * NEAR
        return with(colours.petals) { "%s%03d-%03d-%03d.ico".format(PLAYER_PREFIX, near(red), near(green), near(blue)) }
    }

    /** The shortcuts of the installed Echo show the icon chosen, or the one of the look in use. */
    @Synchronized
    fun updateShortcuts(folder: File) {
        val launcher = ProtocolRegistration.launcher() ?: return
        val chosen = ChosenIcon.state.value
        // The icon of the program itself is the one of the other look.
        val colours = player
        val wanted = chosen?.file ?: when {
            !Look.material3 -> null
            colours != null -> fileOf(colours)
            // At the start, before the player: as Echo was left.
            else -> folder.list { _, name -> name.startsWith(PLAYER_PREFIX) }?.firstOrNull() ?: ICON
        }
        // Another name for each picture: Windows keeps the one of a file it already knows.
        val others = folder.listFiles { f -> ICONS.matches(f.name) && f.name != wanted }.orEmpty()
        if (wanted != null) {
            val icon = File(folder, wanted)
            if (!icon.isFile) icon.writeBytes(FlowerArt.iconFile { chosen?.picture(it) ?: FlowerArt.frame(it, 0f, colours ?: FlowerColours.Echo) })
            WindowsShortcuts.setIcon(launcher, icon, use = true)
        } else {
            others.forEach { WindowsShortcuts.setIcon(launcher, it, use = false) }
        }
        others.forEach { it.delete() }
    }
}
