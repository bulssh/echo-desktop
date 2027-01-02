package dev.echodesktop.app

import androidx.compose.ui.graphics.Color
import dev.echodesktop.app.ui.ThemeMode
import dev.echodesktop.app.ui.ThemeStore
import dev.echodesktop.core.playback.TrackAudioStore
import dev.echodesktop.core.settings.KeyValueStore
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

class SettingsImportTest {
    @TempDir
    lateinit var dir: File

    private fun store(name: String) = KeyValueStore(File(dir, name))

    @Test
    fun `imported settings are used at once and the next change keeps them`() {
        val store = store("settings.json")
        val theme = ThemeStore(store)
        val audio = AudioPrefs(store, null, TrackAudioStore(store("tracks.json")))
        store.importJson("""{"theme":"light","accent_color":"ff8bd5a7","volume":40,"playback_speed":"1.5","bass_boost":6}""")
        theme.reload()
        audio.reload()
        assertEquals(ThemeMode.Light, theme.settings.value.mode)
        assertEquals(Color(0xFF8BD5A7), theme.settings.value.accent)
        assertEquals(40, audio.volume.value)
        assertEquals(1.5, audio.effects.value.speed)
        audio.setEffects(audio.effects.value.copy(skipSilence = true))
        assertEquals(6, store.getInt("bass_boost"))
    }

    @Test
    fun `a look or a theme that no longer exists opens in the dark theme`() {
        val store = store("old.json")
        store.importJson("""{"theme":"glass","app_style":"light"}""")
        assertEquals(ThemeMode.Dark, ThemeStore(store).settings.value.mode)
    }
}
