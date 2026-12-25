package dev.echodesktop.app.ui.components

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpaceKeyTest {
    private val space = SpaceKey()
    private var toggles = 0

    private fun press(key: Key = Key.Spacebar, type: KeyEventType = KeyEventType.KeyDown, modifier: Boolean = false, typing: Boolean = false) =
        space.onKey(key, type, modifier, typing) { toggles++ }

    @Test
    fun `one press toggles once and never reaches the clicked button`() {
        assertTrue(press())
        assertTrue(press()) // repeated while held
        assertTrue(press(type = KeyEventType.KeyUp))
        assertEquals(1, toggles)
        assertTrue(press())
        assertEquals(2, toggles)
    }

    @Test
    fun `a text field and key combinations keep their space`() {
        assertFalse(press(typing = true))
        assertFalse(press(type = KeyEventType.KeyUp, typing = true))
        assertFalse(press(modifier = true))
        assertEquals(0, toggles)
    }

    @Test
    fun `after Tab the focused button gets it, until the next click`() {
        assertFalse(press(Key.Tab))
        assertFalse(press())
        assertFalse(press(type = KeyEventType.KeyUp))
        space.onPointerPressed()
        assertTrue(press())
        assertEquals(1, toggles)
    }
}
