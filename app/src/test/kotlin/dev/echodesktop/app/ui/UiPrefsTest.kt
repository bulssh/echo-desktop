package dev.echodesktop.app.ui

import dev.echodesktop.core.settings.KeyValueStore
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UiPrefsTest {
    @Test
    fun `the technical tools are hidden until developer mode is on, and keep their settings`(@TempDir dir: File) {
        val store = KeyValueStore(File(dir, "settings.json"))
        assertFalse(UiPrefs.read(store).resourceMonitor)
        store.putBoolean(UiPrefs.KEY_DEVELOPER_MODE, true)
        assertTrue(UiPrefs.read(store).resourceMonitor)
        store.putBoolean(UiPrefs.KEY_RESOURCE_MONITOR, false)
        store.putBoolean(UiPrefs.KEY_DEVELOPER_MODE, false)
        assertEquals(false, store.getBoolean(UiPrefs.KEY_RESOURCE_MONITOR))
        store.putBoolean(UiPrefs.KEY_DEVELOPER_MODE, true)
        assertFalse(UiPrefs.read(store).resourceMonitor)
    }
}
