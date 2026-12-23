package dev.echodesktop.platformwindows

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsNetworkTest {
    @Test
    fun `only paid or limited connections are metered`() {
        listOf(0, 1).forEach { assertFalse(WindowsNetwork.Cost(it, roaming = false, overLimit = false).metered) }
        listOf(2, 3).forEach { assertTrue(WindowsNetwork.Cost(it, roaming = false, overLimit = false).metered) }
        assertTrue(WindowsNetwork.Cost(1, roaming = true, overLimit = false).metered)
        assertTrue(WindowsNetwork.Cost(1, roaming = false, overLimit = true).metered)
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Windows gives the cost of the connection`() {
        // The build machine is on an unlimited connection; asked several times, as the application does.
        repeat(3) { assertEquals(WindowsNetwork.Cost(1, roaming = false, overLimit = false), WindowsNetwork.cost()) }
    }
}
