package dev.echodesktop.platformwindows

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.awt.Color
import java.awt.Rectangle
import java.io.File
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

    private companion object {
        // The tests run in java.exe, which the taskbar does not treat as an application by itself.
        const val TEST_APP = "EchoDesktop.Tests"
    }
}
