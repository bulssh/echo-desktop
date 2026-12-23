package dev.echodesktop.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import dev.echodesktop.app.ui.WindowsScreen
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.awt.Rectangle
import java.awt.Robot
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MiniPlayerWindowsTest {
    private fun windows() =
        MiniPlayerWindows(MiniPlayerWindow(false, WindowState(position = WindowPosition(200.dp, 300.dp), size = miniPlayerSize(false))))

    @Test
    fun `the old window stays until the new one is drawn`() {
        val windows = windows()
        val old = windows.current
        assertTrue(windows.toggle())
        assertSame(old, windows.leaving)
        assertFalse(windows.drawn)
        assertFalse(windows.toggle(), "a second click during the replacement is ignored")
        windows.markDrawn(old)
        windows.finish(old)
        assertFalse(windows.drawn)
        assertNotNull(windows.leaving)
        windows.markDrawn(windows.current)
        windows.finish(windows.current)
        assertTrue(windows.drawn)
        assertNull(windows.leaving)
        assertTrue(windows.toggle())
    }

    @Test
    fun `the player never leaves the real screen while the lyrics open and close`() {
        assumeTrue(WindowsScreen.supported)
        val windows = windows()
        lateinit var exit: () -> Unit
        val app = thread {
            application(exitProcessOnExit = false) {
                exit = ::exitApplication
                MiniPlayerWindowHost(windows, "test", null, Color.Red, onClose = {}) { mini ->
                    Column {
                        if (mini.lyrics) Spacer(Modifier.height(MiniLyricsHeight))
                        Box(Modifier.fillMaxSize().background(Color.Red))
                    }
                }
            }
        }
        val robot = Robot()
        // The middle of the player strip, the same on screen with and without lyrics.
        val spot = Rectangle(360, 340, 4, 4)
        fun red(): Boolean {
            val rgb = robot.createScreenCapture(spot).getRGB(1, 1)
            return (rgb shr 16 and 0xFF) > 200 && (rgb shr 8 and 0xFF) < 60 && (rgb and 0xFF) < 60
        }
        fun waitUntil(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 20_000_000_000
            while (!condition()) {
                assertTrue(System.nanoTime() < end, "timeout: $what")
                Thread.sleep(10)
            }
        }
        try {
            waitUntil("first window") { red() }
            Thread.sleep(500)
            repeat(4) { round ->
                SwingUtilities.invokeAndWait { assertTrue(windows.toggle()) }
                var seen = 0
                var missing = 0
                val end = System.nanoTime() + 1_500_000_000
                while (System.nanoTime() < end || windows.leaving != null) {
                    seen++
                    if (!red()) missing++
                    assertTrue(System.nanoTime() < end + 10_000_000_000, "the old window never left")
                }
                println("Mini player replacement $round: $missing of $seen pictures without the player")
                assertEquals(0, missing, "round $round, of $seen pictures")
            }
        } finally {
            SwingUtilities.invokeLater { exit() }
            app.join(5_000)
        }
    }
}
