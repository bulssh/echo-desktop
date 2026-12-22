package dev.echodesktop.telemetry

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The catalog, the code and the documentation must say the same thing. */
class EventCatalogTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }

    @Test
    fun `every recorded event is in the catalog and the reverse`() {
        val call = Regex("(?:Telemetry\\.event|Telemetry\\.trace|TelemetryEvent|[^.]\\bevent)\\(\\s*\"([a-z_]+\\.[a-z_]+)\"")
        val used = root.walk().onEnter { it.name !in setOf("build", ".git", "test") }.filter { it.extension == "kt" }
            .flatMap { f -> call.findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertEquals(emptySet(), used - EventCatalog.byName.keys, "missing in the catalog")
        assertEquals(emptySet(), EventCatalog.byName.keys - used, "never recorded")
    }

    @Test
    fun `the documentation lists every event`() {
        val doc = File(root, "docs/TELEMETRIE.md").readText().replace("\r\n", "\n")
        assertTrue(Exports.eventTable().trim() in doc, "replace the table of docs/TELEMETRIE.md with:\n" + Exports.eventTable())
    }
}
