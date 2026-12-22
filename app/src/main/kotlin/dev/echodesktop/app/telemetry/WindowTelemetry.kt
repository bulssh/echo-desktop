package dev.echodesktop.app.telemetry

import androidx.compose.runtime.tooling.ComposeToolingApi
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.echodesktop.core.telemetry.Telemetry
import java.awt.AWTEvent
import java.awt.Component
import java.awt.Frame
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.util.concurrent.atomic.AtomicLong
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Records what the user does in the windows: state of the main window, clicks with the name of
 * the element, shortcuts and scrolling. Typed text is never read. Runs on the interface thread,
 * only after a real event, and only when a recorder is installed.
 */
object WindowTelemetry {
    private const val CLICK_SLOP = 8.0
    private const val SCROLL_PAUSE_MS = 400
    private const val RESIZE_PAUSE_MS = 600
    private const val MAX_LABEL = 120

    private val actions = AtomicLong()
    private var stateSince = System.nanoTime()

    /** Measures how long each frame of the main window takes to draw, without ever asking for one. */
    fun Modifier.countFrames(): Modifier = if (Telemetry.backend == null) this else drawWithContent {
        if (Telemetry.backend?.recording == true) {
            val start = System.nanoTime()
            drawContent()
            Telemetry.frames.add(System.nanoTime() - start)
        } else {
            drawContent()
        }
    }

    /** Follows the main window. [post] work on the interface thread is timed to detect freezes. */
    fun watchMain(window: ComposeWindow) {
        val backend = Telemetry.backend ?: return
        val update = { onState(window) }
        window.addWindowListener(object : WindowAdapter() {
            override fun windowActivated(e: WindowEvent) = update()
            override fun windowDeactivated(e: WindowEvent) = update()
            override fun windowIconified(e: WindowEvent) = update()
            override fun windowDeiconified(e: WindowEvent) = update()
        })
        val resized = Timer(RESIZE_PAUSE_MS) { onSize(window) }.apply { isRepeats = false }
        window.addComponentListener(object : ComponentAdapter() {
            override fun componentShown(e: ComponentEvent) = update()
            override fun componentHidden(e: ComponentEvent) = update()
            override fun componentResized(e: ComponentEvent) = resized.restart()
            override fun componentMoved(e: ComponentEvent) = resized.restart()
        })
        update()
        Toolkit.getDefaultToolkit().addAWTEventListener(
            Input(), AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK or AWTEvent.KEY_EVENT_MASK,
        )
        backend.watchUi(Thread.currentThread()) { SwingUtilities.invokeLater(it) }
    }

    private fun onState(window: ComposeWindow) {
        val next = when {
            !window.isVisible -> "hidden"
            window.extendedState and Frame.ICONIFIED != 0 -> "minimized"
            window.isActive -> "foreground"
            else -> "background"
        }
        val before = Telemetry.state.window
        if (next == before) return
        Telemetry.state.window = next
        Telemetry.event("app.window") {
            this["from"] = before
            this["to"] = next
            this["previous_state_ms"] = (System.nanoTime() - stateSince) / 1_000_000
        }
        stateSince = System.nanoTime()
    }

    private fun onSize(window: ComposeWindow) = Telemetry.event("app.window_size") {
        this["width"] = window.width; this["height"] = window.height; this["x"] = window.x; this["y"] = window.y
        this["placement"] = window.placement.name
    }

    private class Target(val label: String?, val role: String?, val lookupMicros: Long)

    /** Sees each event before the interface handles it, so what the click causes carries its id. */
    private class Input : AWTEventListener {
        private var pressed: MouseEvent? = null
        private var target: Target? = null
        private var units = 0.0
        private var wheelEvents = 0
        private var horizontal = false
        private val scrollEnd = Timer(SCROLL_PAUSE_MS) { endScroll() }.apply { isRepeats = false }

        override fun eventDispatched(event: AWTEvent) {
            if (Telemetry.backend?.recording != true) return
            // An instrument never breaks a click.
            runCatching {
                when (event) {
                    is MouseWheelEvent -> scroll(event)
                    is MouseEvent -> mouse(event)
                    is KeyEvent -> if (event.id == KeyEvent.KEY_PRESSED) key(event)
                }
            }
        }

        private fun windowOf(component: Component) = component as? ComposeWindow ?: SwingUtilities.getWindowAncestor(component) as? ComposeWindow

        private fun nameOf(window: ComposeWindow) = if (window.isUndecorated) "mini" else "main"

        private fun mouse(e: MouseEvent) {
            when (e.id) {
                MouseEvent.MOUSE_PRESSED -> {
                    pressed = e
                    target = windowOf(e.component)?.let { find(it, e) }
                }
                MouseEvent.MOUSE_RELEASED -> {
                    val from = pressed ?: return
                    val at = target
                    pressed = null
                    val window = windowOf(e.component) ?: return
                    val dx = e.xOnScreen - from.xOnScreen
                    val dy = e.yOnScreen - from.yOnScreen
                    val action = newAction()
                    if (hypot(dx.toDouble(), dy.toDouble()) > CLICK_SLOP) {
                        Telemetry.event("ui.drag") {
                            uiActionId = action
                            this["target"] = at?.label; this["role"] = at?.role; this["dx"] = dx; this["dy"] = dy; this["window"] = nameOf(window)
                            durationMs = e.`when` - from.`when`
                        }
                    } else {
                        Telemetry.event("ui.click") {
                            uiActionId = action
                            this["target"] = at?.label; this["role"] = at?.role
                            this["button"] = when (e.button) { MouseEvent.BUTTON1 -> "left"; MouseEvent.BUTTON2 -> "middle"; MouseEvent.BUTTON3 -> "right"; else -> "side ${e.button}" }
                            this["count"] = e.clickCount; this["x"] = e.x; this["y"] = e.y; this["window"] = nameOf(window)
                            this["lookup_us"] = at?.lookupMicros
                        }
                    }
                }
            }
        }

        private fun newAction() = "ui_${actions.incrementAndGet()}".also(Telemetry::markUiAction)

        /** Shortcuts and special keys only: a key that writes a character is never recorded. */
        private fun key(e: KeyEvent) {
            val command = (e.isControlDown != e.isAltDown || e.isMetaDown) && !e.isAltGraphDown
            val special = e.keyCode in KeyEvent.VK_F1..KeyEvent.VK_F12 || e.keyCode == KeyEvent.VK_ESCAPE
            if (e.keyCode in MODIFIERS || !command && !special) return
            val window = windowOf(e.component) ?: return
            val action = newAction()
            Telemetry.event("ui.shortcut") {
                uiActionId = action
                val held = InputEvent.getModifiersExText(e.modifiersEx)
                this["shortcut"] = (if (held.isEmpty()) "" else "$held+") + KeyEvent.getKeyText(e.keyCode)
                this["window"] = nameOf(window)
            }
        }

        private fun scroll(e: MouseWheelEvent) {
            units += abs(e.preciseWheelRotation)
            wheelEvents++
            horizontal = horizontal || e.isShiftDown
            scrollEnd.restart()
        }

        private fun endScroll() {
            Telemetry.event("ui.scroll") { this["units"] = Math.round(units * 10) / 10.0; this["horizontal"] = horizontal; this["events"] = wheelEvents }
            units = 0.0
            wheelEvents = 0
            horizontal = false
        }

        /** Names the element under the pointer from what screen readers would be told. */
        @OptIn(ExperimentalComposeUiApi::class, ComposeToolingApi::class)
        private fun find(window: ComposeWindow, e: MouseEvent): Target {
            val start = System.nanoTime()
            val point = SwingUtilities.convertPoint(e.component, e.point, window.contentPane)
            val scale = window.graphicsConfiguration.defaultTransform.scaleX
            val x = (point.x * scale).toFloat()
            val y = (point.y * scale).toFloat()
            // Menus and dialogs come last and are drawn on top.
            val path = window.semanticsOwners.toList().asReversed().asSequence().map { pathTo(it.rootSemanticsNode, x, y) }.firstOrNull { it.size > 1 }.orEmpty()
            val hit = path.lastOrNull { SemanticsActions.OnClick in it.config || SemanticsActions.SetText in it.config || SemanticsActions.SetProgress in it.config }
                ?: path.lastOrNull { label(it) != null }
            return Target(hit?.let(::label), hit?.config?.getOrNull(SemanticsProperties.Role)?.toString(), (System.nanoTime() - start) / 1_000)
        }

        private fun pathTo(root: SemanticsNode, x: Float, y: Float): List<SemanticsNode> {
            val path = ArrayList<SemanticsNode>()
            var node: SemanticsNode? = root
            while (node != null) {
                path += node
                node = node.children.lastOrNull { child -> child.boundsInWindow.let { x >= it.left && x < it.right && y >= it.top && y < it.bottom } }
            }
            return path
        }

        private fun label(node: SemanticsNode): String? {
            val config = node.config
            val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
            // What is being typed stays out, passwords or not.
            if (SemanticsActions.SetText in config || SemanticsProperties.Password in config) return "text field" + description?.let { " $it" }.orEmpty()
            val action = config.getOrNull(SemanticsActions.OnClick)?.label
            val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" · ") { it.text }
            return listOfNotNull(action, description, text).firstOrNull(String::isNotBlank)?.take(MAX_LABEL)
        }
    }

    private val MODIFIERS = setOf(KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_ALT, KeyEvent.VK_META, KeyEvent.VK_ALT_GRAPH, KeyEvent.VK_WINDOWS)
}
