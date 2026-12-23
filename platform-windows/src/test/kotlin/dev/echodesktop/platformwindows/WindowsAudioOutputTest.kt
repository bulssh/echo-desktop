package dev.echodesktop.platformwindows

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsAudioOutputTest {
    @Test
    fun `only an output that went away counts as lost`() {
        val active = mutableSetOf("headphones", "speakers")
        val loss = OutputLoss { it in active }
        assertFalse(loss.look("headphones"), "first look")
        assertFalse(loss.look("speakers"), "the user chose the speakers: the headphones are still there")
        assertFalse(loss.look("headphones"))
        active -= "headphones"
        assertTrue(loss.look("speakers"), "headphones unplugged")
        assertFalse(loss.look("speakers"))
        active.clear()
        assertTrue(loss.look(null), "last output removed")
        assertFalse(loss.look(null))
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Windows answers, with or without a sound card`() {
        repeat(2) {
            WindowsAudioOutput().use { output ->
                val id = output.defaultId()
                if (id != null) assertTrue(output.isActive(id), id)
                assertFalse(output.isActive("{0.0.0.00000000}.{00000000-0000-0000-0000-000000000000}"))
            }
        }
    }
}
