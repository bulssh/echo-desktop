package dev.echodesktop.telemetry

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.EngineState
import dev.echodesktop.core.playback.QueueItem
import dev.echodesktop.core.telemetry.EventFilter
import dev.echodesktop.core.telemetry.ExportKind
import dev.echodesktop.core.telemetry.TelemetryEnvironment
import dev.echodesktop.core.telemetry.TelemetryEvent
import dev.echodesktop.core.telemetry.TelemetrySources
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.slf4j.LoggerFactory
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Whole recorder on real files, with invented titles. */
class DevTelemetryTest {
    @TempDir lateinit var dir: File
    private val opened = ArrayList<DevTelemetry>()
    private val secret = listOf("zQ81kLm3", "vX90pRt7", "Wb2Yc6Nd").joinToString("") // invented

    private fun telemetry(sampling: Boolean = false) = DevTelemetry(
        TelemetryEnvironment(dir, "1.0.0-dev.1", listOf("--background"), System.currentTimeMillis(), "user"), sampling, flushMs = 50,
    ).also { it.start(); opened += it }

    @AfterEach fun close() = opened.forEach { it.close("test") }

    private fun DevTelemetry.event(name: String, fill: TelemetryEvent.() -> Unit = {}) = record(TelemetryEvent(name).apply(fill))

    private fun DevTelemetry.listen(item: QueueItem, state: MutableStateFlow<EngineState>, ms: Long = 120) {
        playback.requested(item, "play", 0, true, "ui")
        playback.resolved(item, item.track)
        playback.loading(item, item.track, EngineSource("https://cdn.example.com/x?token=$secret", label = "FLAC"), "stream", emptyMap())
        state.value = EngineState(isPaused = false, isIdle = false, positionMs = state.value.positionMs + 1)
        Thread.sleep(ms)
        state.value = state.value.copy(positionMs = state.value.positionMs + ms)
        Thread.sleep(50)
        playback.ended()
    }

    private val song = QueueItem("source-a", Track(id = "1", title = "Invented Song", artists = listOf(Artist("x", "Nobody"), Artist("y", "Someone")),
        duration = 200, genres = listOf("Test pop"), isrc = "ZZZZZ2600001"))

    @Test
    fun `a session can be read back, exported and holds no secret`() {
        val t = telemetry()
        val state = MutableStateFlow(EngineState())
        t.attach(TelemetrySources(state, { mapOf("audio-codec" to "flac") }, { 1000L }, { 80 }, { 1.0 }))
        t.sessionDetails("settings", mapOf("theme" to "Dark", "password" to secret))
        t.event("search.submitted") { this["query"] = "été"; this["source"] = "source-a" }
        t.listen(song, state)
        t.event("error.reported") { error = IllegalStateException("refused, Authorization: Bearer $secret") }
        LoggerFactory.getLogger("dev.echodesktop.Test").warn("cookie=$secret failed")
        t.event("settings.changed") { this["setting"] = "volume"; this["old"] = 10; this["new"] = 20 }
        t.event("settings.changed") { this["setting"] = "volume"; this["old"] = 20; this["new"] = 30 }
        Thread.sleep(900)

        val events = t.console.events(EventFilter(newestFirst = false))
        val names = events.rows.map { it[events.columns.indexOf("name")] }
        assertEquals("app.start", names.first())
        assertTrue(names.containsAll(listOf("playback.started", "playback.first_sound", "playback.ended", "error.reported")), "$names")
        assertEquals(1, names.count { it == "settings.changed" })
        val change = events.rows.single { it[events.columns.indexOf("name")] == "settings.changed" }[events.columns.indexOf("props")].orEmpty()
        assertTrue("\"old\":10" in change && "\"new\":30" in change && "\"changes\":2" in change, change)
        assertEquals(1, t.console.events(EventFilter(name = "search", text = "été")).rows.size)
        assertEquals(emptyList(), t.console.checkSchema())

        val listens = t.console.view("w_listens")
        assertEquals("Invented Song", listens.value(0, "title"))
        assertEquals("Nobody; Someone", listens.value(0, "artists"))
        assertEquals("1", listens.value(0, "completed"))
        // Every ready-made table must run.
        t.console.views().forEach { v -> t.console.view(v.name) }

        assertTrue("Invented Song" in t.console.report())
        val csv = t.console.exportView("w_listens").readText()
        assertTrue(csv.lines().first().startsWith("\uFEFFlocal,day,hour"), csv)
        val files = ExportKind.entries.map { t.console.export(it) }
        val bundle = files.single { it.name.startsWith("bug-bundle") }
        ZipFile(bundle).use { zip ->
            assertNotNull(zip.getEntry("rapport.md"))
            assertTrue(zip.getInputStream(zip.getEntry("events.jsonl")).reader().readLines().all { it.startsWith("{") && it.endsWith("}") })
        }
        t.close("test")
        dir.walk().filter { it.isFile && it.extension in setOf("db", "db-wal", "md", "csv") }.forEach { f ->
            assertFalse(secret in f.readBytes().toString(Charsets.ISO_8859_1), "secret in ${f.name}")
        }
        files.filter { it.extension == "zip" }.forEach { f ->
            ZipFile(f).use { zip -> zip.entries().asSequence().forEach { e -> assertFalse(secret in zip.getInputStream(e).reader().readText(), "secret in ${f.name}/${e.name}") } }
        }
    }

    private fun threads() = Thread.getAllStackTraces().keys.filter { it.isAlive }.map { it.name }.filter { it in setOf("telemetry-sampler", "telemetry-ui-watch") }

    @Test
    fun `the switch stops everything at once, is remembered, and keeps what is recorded`() {
        // The threads of an earlier test may still be ending.
        val end = System.nanoTime() + 5_000_000_000
        while (threads().isNotEmpty() && System.nanoTime() < end) Thread.sleep(20)
        val t = telemetry(sampling = true)
        t.watchUi(Thread.currentThread()) { it.run() }
        val state = MutableStateFlow(EngineState())
        t.attach(TelemetrySources(state, { emptyMap() }, { null }, { 80 }, { 1.0 }))
        t.listen(song, state)
        t.event("search.submitted") { this["query"] = "one" }
        assertEquals(2, threads().size)
        t.console.update(t.console.settings.value.copy(enabled = false))
        Thread.sleep(300)
        assertEquals(emptyList(), threads())
        assertFalse(t.recording)
        val events = t.console.events(EventFilter()).rows.size
        t.listen(song, state)
        LoggerFactory.getLogger("dev.echodesktop.Test").warn("not recorded")
        assertEquals(events, t.console.events(EventFilter()).rows.size)
        assertEquals(1, t.console.view("w_listens").rows.size)
        assertEquals("telemetry_off", t.console.sessions().value(0, "end_reason"))
        t.close("test")

        // The next launch stays off and opens no database until somebody looks at the data.
        val files = listOf(File(dir, "dev-telemetry/telemetry.db"), File(dir, "listening/listening.db"))
        val before = files.map { it.lastModified() to it.length() }
        val next = telemetry(sampling = true)
        next.listen(song, state)
        assertEquals(before, files.map { it.lastModified() to it.length() })
        assertEquals(emptyList(), threads())
        assertEquals(1, next.console.sessions().rows.size)

        next.console.update(next.console.settings.value.copy(enabled = true))
        next.event("search.submitted") { this["query"] = "two" }
        assertEquals(2, next.console.sessions().rows.size)
        assertEquals(1, next.console.events(EventFilter(text = "two")).rows.size)
    }

    @Test
    fun `switched off before the databases are open, the session is still closed properly`() {
        val t = telemetry()
        t.console.update(t.console.settings.value.copy(enabled = false))
        assertEquals("telemetry_off", t.console.sessions().value(0, "end_reason"))
    }

    @Test
    fun `clearing the journal keeps the listening registry`() {
        val t = telemetry()
        val state = MutableStateFlow(EngineState())
        t.attach(TelemetrySources(state, { emptyMap() }, { null }, { 80 }, { 1.0 }))
        t.listen(song, state)
        t.console.clear()
        assertEquals(0, t.console.view("v_playbacks").rows.size)
        assertEquals(1, t.console.view("w_listens").rows.size)
        t.console.clear(listeningToo = true)
        assertEquals(0, t.console.view("w_listens").rows.size)
    }

    @Test
    fun `listening goes on without the debug journal`() {
        val t = telemetry()
        t.update(t.settings.value.copy(recording = false))
        val state = MutableStateFlow(EngineState())
        t.attach(TelemetrySources(state, { emptyMap() }, { null }, { 80 }, { 1.0 }))
        t.console.stats()
        t.recorder.flush()
        val before = t.console.events(EventFilter()).rows.size
        t.listen(song, state)
        assertEquals(before, t.console.events(EventFilter()).rows.size)
        assertEquals(1, t.console.view("w_listens").rows.size)
        t.close("test")
        assertFalse(telemetry().recording, "the choice is remembered")
    }

    @Test
    fun `a killed run is reported by the next one`() {
        val first = telemetry()
        first.event("ui.screen") { this["screen"] = "Home" }
        first.recorder.flush()
        first.recorder.close() // no clean end, as with a crash
        val next = telemetry()
        next.recorder.flush()
        val found = next.console.events(EventFilter(name = "app.unclean_end"))
        assertEquals(1, found.rows.size)
        assertTrue("ui.screen" in found.value(0, "props").orEmpty())
        val sessions = next.console.view("v_sessions")
        assertEquals("unclean", sessions.value(sessions.rows.indexOfFirst { it[0] == first.sessionId }, "end_reason"))
    }

    @Test
    fun `an unreadable database is put aside`() {
        File(dir, "dev-telemetry").mkdirs()
        File(dir, "dev-telemetry/telemetry.db").writeText("not a database".repeat(200))
        val t = telemetry()
        t.event("ui.screen") { this["screen"] = "Home" }
        assertTrue(t.console.events(EventFilter(name = "ui.screen")).rows.isNotEmpty())
        assertTrue(File(dir, "dev-telemetry").list()!!.any { "corrupt" in it })
    }

    @Test
    fun `old data is purged, listening is not`() {
        val t = telemetry()
        t.recorder.write(Target.Debug) { db ->
            db.run("INSERT INTO logs(session_id, ts_ms, local, source, level, message) VALUES('old', 1000, '', 'app', 'INFO', 'old line')")
            t.purge(db)
        }
        t.recorder.flush()
        assertEquals(0, t.console.view("v_logs").rows.count { "old line" in it })
    }

    @Test
    fun `samples hold the resources of the process`() {
        val t = telemetry(sampling = true)
        t.update(t.settings.value.copy(sampleMs = 250, hiddenSampleMs = 1_000))
        // A busy build machine can take long to start sampling.
        val limit = System.nanoTime() + 30_000_000_000
        do {
            Thread.sleep(500)
            val ready = t.console.series(t.sessionId, "ram_mb").size >= 2 && t.console.view("v_cost_by_screen").rows.isNotEmpty()
        } while (!ready && System.nanoTime() < limit)
        val ram = t.console.series(t.sessionId, "ram_mb")
        assertTrue(ram.size >= 2 && ram.all { it.second > 10 }, "$ram")
        assertTrue(t.console.view("v_cost_by_screen").rows.isNotEmpty())
    }
}
