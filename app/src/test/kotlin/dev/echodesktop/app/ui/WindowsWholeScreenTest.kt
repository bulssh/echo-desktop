package dev.echodesktop.app.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.test.assertEquals

/** A real window goes to the whole screen and comes back, border included. */
class WindowsWholeScreenTest {
    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `a floating window comes back as it was`() = checkReturnTo(WindowPlacement.Floating)

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `a maximized window comes back maximized`() = checkReturnTo(WindowPlacement.Maximized)

    private fun checkReturnTo(placement: WindowPlacement) {
        val state = WindowState(placement = placement)
        val wholeScreen = WholeScreen(state)
        val full = mutableStateOf(false)
        val open = mutableStateOf(true)
        val opened = CompletableFuture<ComposeWindow>()
        val app = thread(name = "whole-screen-test") {
            application(exitProcessOnExit = false) {
                if (open.value) Window(onCloseRequest = {}, state = state) {
                    LaunchedEffect(full.value) { if (full.value) wholeScreen.enter() else wholeScreen.leave() }
                    Text("Whole screen")
                    opened.complete(window)
                }
            }
        }
        try {
            val window = opened.get(30, TimeUnit.SECONDS)
            Thread.sleep(SETTLE_MS)
            val before = look(window)
            assertEquals(placement, before.placement)
            repeat(2) {
                SwingUtilities.invokeAndWait { full.value = true }
                Thread.sleep(SETTLE_MS)
                assertEquals(WindowPlacement.Fullscreen, look(window).placement)
                SwingUtilities.invokeAndWait { full.value = false }
                Thread.sleep(SETTLE_MS)
                assertEquals(before, look(window))
                assertEquals(placement, state.placement)
            }
        } finally {
            open.value = false
            app.join(10_000)
        }
    }

    private data class Look(val placement: WindowPlacement, val bounds: java.awt.Rectangle, val caption: Boolean)

    private fun look(window: ComposeWindow): Look {
        var look: Look? = null
        SwingUtilities.invokeAndWait {
            val style = NativeLibrary.getInstance("user32").getFunction("GetWindowLongW")
                .invokeInt(arrayOf<Any?>(Pointer(Native.getWindowID(window)), GWL_STYLE))
            look = Look(window.placement, window.bounds, style and WS_CAPTION == WS_CAPTION)
        }
        return checkNotNull(look)
    }

    private companion object {
        const val SETTLE_MS = 2_000L
        const val GWL_STYLE = -16
        const val WS_CAPTION = 0x00C00000
    }
}
