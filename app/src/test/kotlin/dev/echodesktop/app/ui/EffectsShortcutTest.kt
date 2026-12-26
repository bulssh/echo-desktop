package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.screens.SettingsPage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EffectsShortcutTest {
    private val navigator = Navigator()
    private val effects = EffectsShortcut(navigator)

    @BeforeEach
    @AfterEach
    fun firstPage() { SettingsPage.current = SettingsPage.Appearance }

    @Test
    fun `a second click goes back to the page that was open`() {
        navigator.root(Screen.Library)
        navigator.open(Screen.History)
        effects.toggle()
        assertTrue(effects.isOpen)
        effects.toggle()
        assertFalse(effects.isOpen)
        assertEquals(Screen.History, navigator.current)
        assertEquals(Screen.Library, navigator.top)
        assertEquals(SettingsPage.Appearance, SettingsPage.current)
    }

    @Test
    fun `from another page of the settings, a second click shows that page again`() {
        navigator.root(Screen.Settings)
        SettingsPage.current = SettingsPage.Playback
        effects.toggle()
        assertTrue(effects.isOpen)
        effects.toggle()
        assertEquals(Screen.Settings, navigator.current)
        assertEquals(SettingsPage.Playback, SettingsPage.current)
    }

    @Test
    fun `the back button also leaves the effects`() {
        navigator.root(Screen.Library)
        effects.toggle()
        assertTrue(navigator.back())
        assertEquals(Screen.Library, navigator.current)
        effects.toggle()
        effects.toggle()
        assertEquals(Screen.Library, navigator.current)
    }

    @Test
    fun `effects opened from the menu close on the home page`() {
        navigator.root(Screen.Settings)
        SettingsPage.current = SettingsPage.Effects
        effects.toggle()
        assertEquals(Screen.Home, navigator.current)
    }
}
