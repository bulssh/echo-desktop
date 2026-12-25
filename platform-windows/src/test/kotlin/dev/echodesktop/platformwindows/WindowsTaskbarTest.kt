package dev.echodesktop.platformwindows

import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.awt.Color
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Rectangle
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.test.assertEquals

class WindowsTaskbarTest {
    @Test
    fun `buttons are laid out as Windows reads them`() {
        val shape = Rectangle(4, 4, 16, 16)
        val memory = WindowsThumbButtons.describe(listOf(ThumbButton("Play", shape), ThumbButton("Next", shape, enabled = false)), listOf(null, null))
        assertEquals(2 * WindowsThumbButtons.STRUCT_SIZE, memory.size())
        val next = WindowsThumbButtons.STRUCT_SIZE
        assertEquals(memory.getInt(4) + 1, memory.getInt(next + 4))
        assertEquals(0, memory.getInt(WindowsThumbButtons.FLAGS_AT))
        assertEquals(1, memory.getInt(next + WindowsThumbButtons.FLAGS_AT))
    }

    @Test
    fun `an icon keeps its transparent margin`() {
        val image = ImageIO.read(WindowsThumbButtons.png(Rectangle(4, 4, 16, 16), Color.WHITE).inputStream())
        assertEquals(0, image.getRGB(0, 0) ushr 24)
        assertEquals(-1, image.getRGB(16, 16))
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Windows takes the jump list`() {
        val java = File(System.getProperty("java.home"), "bin/java.exe")
        ShellCom.run { WindowsJumpList.write(java, listOf(WindowsJumpList.Entry("Été", "echo://music/test")), TEST_APP) }.getOrThrow()
        ShellCom.run { WindowsJumpList.write(java, emptyList(), TEST_APP) }.getOrThrow()
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `a click reaches the player and nothing else`() {
        val clicks = LinkedBlockingQueue<Int>()
        val failures = LinkedBlockingQueue<Throwable>()
        val handler = Native.getCallbackExceptionHandler()
        Native.setCallbackExceptionHandler { _, e -> failures.add(e) }
        val frame = Frame("Taskbar test")
        try {
            EventQueue.invokeAndWait { frame.setSize(300, 200); frame.isVisible = true }
            WindowsThumbButtons(frame, clicks::add).use {
                val command = (WindowsThumbButtons.CLICKED shl 16) or (WindowsThumbButtons.FIRST_ID + 2)
                User32.INSTANCE.SendMessage(
                    WinDef.HWND(Native.getWindowPointer(frame)), WindowsThumbButtons.WM_COMMAND,
                    WinDef.WPARAM(command.toLong()), WinDef.LPARAM(0),
                )
                assertEquals(2, clicks.poll(10, TimeUnit.SECONDS))
                assertEquals(null, failures.poll(1, TimeUnit.SECONDS))
            }
        } finally {
            Native.setCallbackExceptionHandler(handler)
            frame.dispose()
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Windows takes the progress of downloads`() {
        val frame = Frame("Progress test")
        try {
            EventQueue.invokeAndWait { frame.setSize(300, 200); frame.isVisible = true }
            for (step in listOf(0f, 0.5f, 1f, null)) WindowsTaskbarProgress.show(frame, step).getOrThrow()
        } finally {
            frame.dispose()
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `the shortcut of the program takes the icon of the look and gives it back`(@TempDir folder: File) {
        val java = File(System.getProperty("java.home"), "bin/java.exe")
        val icon = File(folder, "look.ico").apply { writeBytes(ByteArray(1)) }
        val link = File(folder, "java.lnk")
        val script = "\$s=(New-Object -ComObject WScript.Shell).CreateShortcut('$link');\$s.TargetPath='$java';\$s.Save()"
        assertEquals(0, ProcessBuilder("powershell", "-NoProfile", "-Command", script).inheritIO().start().waitFor())
        assertEquals(listOf(link), WindowsShortcuts.shortcutsIn(folder, "java"))
        ShellCom.run {
            assertEquals(false, WindowsShortcuts.apply(link, File(folder, "other.exe"), icon, use = true))
            assertEquals(true, WindowsShortcuts.apply(link, java, icon, use = true))
            assertEquals(icon.absolutePath.lowercase(), WindowsShortcuts.iconOf(link).lowercase())
            assertEquals(false, WindowsShortcuts.apply(link, java, icon, use = true))
            assertEquals(true, WindowsShortcuts.apply(link, java, icon, use = false))
            assertEquals(java.absolutePath.lowercase(), WindowsShortcuts.iconOf(link).lowercase())
        }.getOrThrow()
    }

    private companion object {
        // The tests run in java.exe, which the taskbar does not treat as an application by itself.
        const val TEST_APP = "EchoDesktop.Tests"
    }
}
