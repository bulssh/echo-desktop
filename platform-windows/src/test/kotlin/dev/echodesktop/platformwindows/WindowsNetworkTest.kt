package dev.echodesktop.platformwindows

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsNetworkTest {
    @Test
    fun `only paid or limited connections are metered`() {
        listOf(0, 0x1, 0x20000, 0x1 or 0x20000).forEach { assertFalse(WindowsNetwork.isMetered(it), "0x%x".format(it)) }
        listOf(0x2, 0x4, 0x2 or 0x10000, 0x40000).forEach { assertTrue(WindowsNetwork.isMetered(it), "0x%x".format(it)) }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Windows gives the cost of the connection`() {
        repeat(3) { assertFalse(WindowsNetwork.isMetered(WindowsNetwork.cost())) }
    }
}
