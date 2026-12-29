package dev.echodesktop.app.ui

import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowPlacement
import org.slf4j.LoggerFactory
import java.awt.Dimension
import java.awt.Frame
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.beans.PropertyChangeListener
import javax.swing.Timer
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Gives the main window a size suited to each screen. Windows keeps the real size of a window that changes screens: one that
 * leaves room on a large screen covers a small one. Sizes are in the units of the interface, which the zoom of Windows is already in.
 */
class ScreenFit private constructor(private val window: ComposeWindow) : AutoCloseable {
    private data class Screen(val usable: Rectangle, val zoom: Double)

    private var last: Screen? = null

    /** Size of the window on each screen it has been on. */
    private val sizes = HashMap<Screen, Dimension>()

    /** The window is left alone while it moves: Windows would undo a change made in the middle. */
    private val settled = Timer(QUIET_MS) { onSettled() }.apply { isRepeats = false }
    private val moves = object : ComponentAdapter() {
        override fun componentResized(e: ComponentEvent) = settled.restart()
        override fun componentMoved(e: ComponentEvent) = settled.restart()
        override fun componentShown(e: ComponentEvent) = settled.restart()
    }
    private val screenChanges = PropertyChangeListener { settled.restart() }

    init {
        window.addComponentListener(moves)
        window.addPropertyChangeListener(SCREEN, screenChanges)
        settled.restart()
    }

    private fun onSettled() {
        if (!window.isShowing || window.extendedState and Frame.ICONIFIED != 0) return
        // Its size is then the one of the screen. It is adapted when it floats again.
        if (window.placement != WindowPlacement.Floating || WindowsScreen.isSnapped(window)) return
        if (WindowsScreen.isMouseHeld()) return settled.restart()
        val now = screen()
        val before = last
        last = now
        if (before != null && before != now) {
            val known = sizes[now]
            val old = sizes[before] ?: window.size
            val size = known ?: fitted(old, before.usable.size, now.usable.size)
            val bounds = placed(window.bounds, size, now.usable)
            if (bounds != window.bounds) {
                log.info("Another screen: window of {}x{} now {}x{}", window.width, window.height, bounds.width, bounds.height)
                window.bounds = bounds
            }
        }
        sizes[now] = window.size
    }

    private fun screen(): Screen {
        val configuration = window.graphicsConfiguration
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
        val all = configuration.bounds
        val usable = Rectangle(all.x + insets.left, all.y + insets.top, all.width - insets.left - insets.right, all.height - insets.top - insets.bottom)
        return Screen(usable, configuration.defaultTransform.scaleX)
    }

    override fun close() {
        settled.stop()
        window.removeComponentListener(moves)
        window.removePropertyChangeListener(SCREEN, screenChanges)
    }

    companion object {
        private val log = LoggerFactory.getLogger(ScreenFit::class.java)
        private const val SCREEN = "graphicsConfiguration"
        private const val QUIET_MS = 200

        /** The size at the first start: a window does not grow beyond it by itself. */
        private val USUAL = Dimension(1280, 800)

        /** A window is not made smaller than this, where the whole interface is still at ease. */
        private val EASY = Dimension(1000, 640)
        private const val MOST = 0.92

        fun follow(window: ComposeWindow) = ScreenFit(window)

        /** Size on a screen of [to] for a window of [size] on a screen of [from]: the same share of it, within reason. */
        internal fun fitted(size: Dimension, from: Dimension, to: Dimension) = Dimension(
            fitted(size.width, from.width, to.width, USUAL.width, EASY.width),
            fitted(size.height, from.height, to.height, USUAL.height, EASY.height),
        )

        private fun fitted(size: Int, from: Int, to: Int, usual: Int, easy: Int): Int {
            val share = size.toDouble() / from.coerceAtLeast(1) * to
            return share.coerceAtLeast(min(size, easy).toDouble())
                .coerceAtMost(maxOf(size, usual).toDouble())
                .coerceAtMost(to * MOST).roundToInt()
        }

        /** [size] around the same middle and with the same top as [now], inside [usable]. */
        internal fun placed(now: Rectangle, size: Dimension, usable: Rectangle): Rectangle {
            if (abs(now.width - size.width) <= 2 && abs(now.height - size.height) <= 2) return now
            val x = (now.x + (now.width - size.width) / 2).coerceIn(usable.x, maxOf(usable.x, usable.x + usable.width - size.width))
            val y = now.y.coerceIn(usable.y, maxOf(usable.y, usable.y + usable.height - size.height))
            return Rectangle(x, y, size.width, size.height)
        }
    }
}
