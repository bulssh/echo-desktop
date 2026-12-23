package dev.echodesktop.platformwindows

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class WindowsAccentTest {
    @Test
    fun `the default blue of Windows is read as blue`() {
        assertEquals(0xFF0078D4.toInt(), WindowsAccent.fromAbgr(0xFFD47800.toInt()))
    }
}
