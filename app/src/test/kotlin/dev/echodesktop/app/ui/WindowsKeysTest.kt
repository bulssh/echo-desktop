package dev.echodesktop.app.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.sun.jna.NativeLibrary
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.test.assertEquals

/** Presses real keys, as Echo's main window gets them: it is created before the services are ready. */
class WindowsKeysTest {
    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Alt and an arrow reach a window created before its services`() {
        val pressed = LinkedBlockingQueue<String>()
        val services = mutableStateOf<String?>(null)
        val opened = CompletableFuture<ComposeWindow>()
        val open = mutableStateOf(true)
        val app = thread(name = "window-keys-test") {
            application(exitProcessOnExit = false) {
                val ready = services.value
                if (open.value) {
                    Window(
                        onCloseRequest = {},
                        onPreviewKeyEvent = latestKeyHandler { e ->
                            if (e.type == KeyEventType.KeyDown && e.isAltPressed && e.key == Key.DirectionLeft) pressed.add("$ready")
                            false
                        },
                    ) {
                        Text("Keys")
                        opened.complete(window)
                    }
                }
            }
        }
        try {
            val window = opened.get(30, TimeUnit.SECONDS)
            SwingUtilities.invokeAndWait { services.value = "ready"; window.toFront() }
            Thread.sleep(3_000)
            val focus = "window focused: ${window.isFocused}, focus on ${window.focusOwner?.javaClass?.name}"
            send(ALT, 0)
            send(LEFT, EXTENDED)
            send(LEFT, EXTENDED or KEY_UP)
            send(ALT, KEY_UP)
            assertEquals("ready", pressed.poll(10, TimeUnit.SECONDS), focus)
        } finally {
            open.value = false
            app.join(10_000)
        }
    }

    private fun send(key: Int, flags: Int) {
        val user32 = NativeLibrary.getInstance("user32")
        val scan = user32.getFunction("MapVirtualKeyW").invokeInt(arrayOf<Any?>(key, 0))
        user32.getFunction("keybd_event").invokeVoid(arrayOf<Any?>(key.toByte(), scan.toByte(), flags, null))
    }

    private companion object {
        const val ALT = 0x12
        const val LEFT = 0x25
        const val EXTENDED = 1
        const val KEY_UP = 2
    }
}
