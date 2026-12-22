package dev.echodesktop.telemetry

import dev.echodesktop.core.telemetry.TelemetryEnvironment
import dev.echodesktop.core.telemetry.TelemetryEvent
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What an event costs to the code that records it. The limit is wide: it only catches a mistake such as a write on the caller's thread. */
class CostTest {
    @TempDir lateinit var dir: File

    @Test
    fun `recording an event stays far below a frame`() {
        val t = DevTelemetry(TelemetryEnvironment(dir, "1.0.0-dev.1", emptyList(), System.currentTimeMillis(), "user"), sampling = false).also { it.start() }
        fun one(i: Int): Long {
            val start = System.nanoTime()
            t.record(TelemetryEvent("ui.click").apply { this["target"] = "Button $i"; this["x"] = i; this["window"] = "main" })
            return System.nanoTime() - start
        }
        repeat(ROUND) { one(it) }
        t.recorder.flush()
        val times = LongArray(ROUND) { one(it) }.apply { sort() }
        t.recorder.flush()
        val stats = t.console.stats()
        println("event cost: median ${times[ROUND / 2] / 1000.0} us, 99 % ${times[ROUND * 99 / 100] / 1000.0} us; longest write ${stats.maxWriteMs} ms for ${stats.written} rows")
        assertEquals(0, stats.dropped)
        assertTrue(times[ROUND / 2] < 1_000_000, "median ${times[ROUND / 2]} ns")
        t.close("test")
    }

    private companion object {
        const val ROUND = 3_000
    }
}
