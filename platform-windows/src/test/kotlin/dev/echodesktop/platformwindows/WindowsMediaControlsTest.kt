package dev.echodesktop.platformwindows

import com.sun.jna.NativeLibrary
import dev.echodesktop.core.playback.RemoteCommand
import dev.echodesktop.core.playback.SystemMediaState
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Presses the real media keys: only on Windows, where the whole chain up to the player is checked. */
class WindowsMediaControlsTest {
    private val playing = SystemMediaState("Test tone", "Test artist", null, isPlaying = true, positionMs = 1_000, durationMs = 60_000)

    private fun press(key: Int) {
        val event = NativeLibrary.getInstance("user32").getFunction("keybd_event")
        event.invokeVoid(arrayOf<Any?>(key.toByte(), 0.toByte(), EXTENDED, null))
        event.invokeVoid(arrayOf<Any?>(key.toByte(), 0.toByte(), EXTENDED or KEY_UP, null))
    }

    @Test
    fun `media keys reach the player`() {
        assumeTrue(WindowsPlatform.isWindows)
        val commands = LinkedBlockingQueue<RemoteCommand>()
        WindowsMediaControls(onCommand = commands::add, onSeek = {}).use { controls ->
            controls.update(playing)
            Thread.sleep(SETTLE_MS)
            fun expect(key: Int, command: RemoteCommand) {
                press(key)
                assertEquals(command, commands.poll(10, TimeUnit.SECONDS), "key 0x%x".format(key))
            }
            expect(NEXT, RemoteCommand.Next)
            expect(PREVIOUS, RemoteCommand.Previous)
            expect(PLAY_PAUSE, RemoteCommand.Pause)
            controls.update(playing.copy(isPlaying = false))
            Thread.sleep(SETTLE_MS)
            expect(PLAY_PAUSE, RemoteCommand.Play)
            controls.update(playing)
            Thread.sleep(SETTLE_MS)
            expect(STOP, RemoteCommand.Stop)
        }
    }

    @Test
    fun `media keys work while an application window has the focus`() {
        assumeTrue(WindowsPlatform.isWindows)
        val commands = LinkedBlockingQueue<RemoteCommand>()
        val frame = java.awt.Frame("Media keys test")
        try {
            java.awt.EventQueue.invokeAndWait {
                frame.setSize(300, 200)
                frame.isVisible = true
                frame.toFront()
                frame.requestFocus()
            }
            WindowsMediaControls(onCommand = commands::add, onSeek = {}).use { controls ->
                controls.update(playing)
                Thread.sleep(SETTLE_MS)
                assertTrue(frame.isFocused, "the test window has the focus")
                press(NEXT)
                assertEquals(RemoteCommand.Next, commands.poll(10, TimeUnit.SECONDS))
                press(PLAY_PAUSE)
                assertEquals(RemoteCommand.Pause, commands.poll(10, TimeUnit.SECONDS))
                // One press is one command, not one per window.
                assertEquals(null, commands.poll(1, TimeUnit.SECONDS))
            }
        } finally {
            frame.dispose()
        }
    }

    private companion object {
        const val NEXT = 0xB0
        const val PREVIOUS = 0xB1
        const val STOP = 0xB2
        const val PLAY_PAUSE = 0xB3
        const val EXTENDED = 1
        const val KEY_UP = 2
        const val SETTLE_MS = 1_500L
    }
}
