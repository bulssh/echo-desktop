package dev.echodesktop.app.ui

import androidx.compose.material3.Text
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import com.sun.jna.NativeLibrary
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.SwingUtilities

/** Presses Alt and an arrow for real, as a keyboard does (extended key) and as some tools do. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class WindowsKeysTest {
    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Alt and an arrow reach the window`() {
        val seen = CopyOnWriteArrayList<String>()
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait {
            window = ComposeWindow().apply {
                setContent(onPreviewKeyEvent = { e ->
                    seen += "${e.key} alt=${e.isAltPressed} ${e.awtEventOrNull?.paramString()}"
                    false
                }) { Text("Keys") }
                setSize(400, 300)
                isVisible = true
                toFront()
                requestFocus()
            }
        }
        try {
            Thread.sleep(3_000)
            for (flags in listOf(1, 0)) {
                seen += "--- flags $flags, focused ${window.isFocused}"
                press(ALT, 0, LEFT, flags)
                Thread.sleep(1_000)
            }
            println(seen.joinToString("\n", "KEYS\n"))
            throw AssertionError(seen.joinToString("\n", "KEYS\n"))
        } finally {
            SwingUtilities.invokeAndWait { window.dispose() }
        }
    }

    private fun press(modifier: Int, modifierFlags: Int, key: Int, flags: Int) {
        send(modifier, modifierFlags)
        send(key, flags)
        send(key, flags or KEY_UP)
        send(modifier, modifierFlags or KEY_UP)
    }

    private fun send(key: Int, flags: Int) {
        val scan = NativeLibrary.getInstance("user32").getFunction("MapVirtualKeyW").invokeInt(arrayOf<Any?>(key, 0))
        NativeLibrary.getInstance("user32").getFunction("keybd_event").invokeVoid(arrayOf<Any?>(key.toByte(), scan.toByte(), flags, null))
    }

    private companion object {
        const val ALT = 0x12
        const val LEFT = 0x25
        const val KEY_UP = 2
    }
}
