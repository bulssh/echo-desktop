package dev.echodesktop.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

class AppConfigTest {
    @TempDir lateinit var dir: File

    private val defaults = """{"network":{"connectTimeoutSeconds":20,"readTimeoutSeconds":60},"updates":{"checkIntervalHours":2}}"""

    @Test
    fun `bundled defaults are used without a user file`() {
        val c = AppConfig.load(defaults, File(dir, "config.json"))
        assertEquals(20, c.network.connectTimeoutSeconds)
        assertEquals(2, c.updates.checkIntervalHours)
    }

    @Test
    fun `a user file overrides only the keys it contains`() {
        val user = File(dir, "config.json").apply { writeText("""{"network":{"readTimeoutSeconds":90},"unknown":true}""") }
        val c = AppConfig.load(defaults, user)
        assertEquals(20, c.network.connectTimeoutSeconds)
        assertEquals(90, c.network.readTimeoutSeconds)
    }

    @Test
    fun `a user file saved with a byte order mark is read`() {
        val user = File(dir, "config.json").apply { writeText("\uFEFF{\"network\":{\"readTimeoutSeconds\":90}}") }
        assertEquals(90, AppConfig.load(defaults, user).network.readTimeoutSeconds)
    }

    @Test
    fun `out of range and unsafe values are clamped`() {
        val user = File(dir, "config.json").apply {
            writeText("""{"network":{"connectTimeoutSeconds":-5},"updates":{"maxExtensionSizeMb":100000},"playback":{"bufferMb":1}}""")
        }
        val c = AppConfig.load(defaults, user)
        assertEquals(1, c.network.connectTimeoutSeconds)
        assertEquals(300, c.updates.maxExtensionSizeMb)
        assertEquals(8, c.playback.bufferMb)
    }

    @Test
    fun `a corrupt user file is ignored`() {
        val user = File(dir, "config.json").apply { writeText("{not json") }
        assertEquals(AppConfig.load(defaults, null), AppConfig.load(defaults, user))
        val wrongType = File(dir, "config2.json").apply { writeText("""{"network":{"readTimeoutSeconds":"soon"}}""") }
        assertEquals(AppConfig(), AppConfig.load(null, wrongType))
    }
}
