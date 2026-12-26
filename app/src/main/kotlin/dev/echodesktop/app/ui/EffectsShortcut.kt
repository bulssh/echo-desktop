package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.screens.SettingsPage

/** "Audio effects" button of the player bar: opens these settings, and a second click goes back to what was on screen. */
class EffectsShortcut(private val navigator: Navigator) {
    /** Settings page shown before the effects. */
    private var pageBefore = SettingsPage.Appearance

    /** The effects were opened from another page of the settings, which stay open. */
    private var fromSettings = false

    val isOpen: Boolean get() = navigator.current == Screen.Settings && SettingsPage.current == SettingsPage.Effects

    fun toggle() {
        if (isOpen) return close()
        if (SettingsPage.current != SettingsPage.Effects) pageBefore = SettingsPage.current
        fromSettings = navigator.current == Screen.Settings
        SettingsPage.current = SettingsPage.Effects
        navigator.open(Screen.Settings)
    }

    private fun close() {
        // Opened from the menu, the settings have no page behind them.
        if (!fromSettings && !navigator.back()) navigator.root(Screen.Home)
        fromSettings = false
        SettingsPage.current = pageBefore
    }
}
