package dev.echodesktop.telemetry

import dev.echodesktop.core.telemetry.EventFilter
import dev.echodesktop.core.telemetry.ExportKind
import dev.echodesktop.core.telemetry.TelemetryConsole
import dev.echodesktop.core.telemetry.TelemetrySettings
import dev.echodesktop.core.telemetry.TelemetryStats
import dev.echodesktop.core.telemetry.TelemetryTable
import dev.echodesktop.core.telemetry.TelemetryView
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.sql.Connection

/** Reads the two databases through short-lived read-only connections, so the writer is never blocked. */
internal class DevConsole(private val owner: DevTelemetry) : TelemetryConsole {
    override val settings: StateFlow<TelemetrySettings> get() = owner.settings
    override val folder: File get() = owner.folder
    private val exports get() = File(folder, "exports").apply { mkdirs() }

    override fun update(settings: TelemetrySettings) = owner.update(settings)

    private fun <T> read(file: File, block: (Connection) -> T): T {
        // Switched off since the launch: the databases are only opened when somebody looks at them.
        owner.recorder.start()
        owner.recorder.flush()
        return Sql.open(file, readOnly = true).use(block)
    }

    private fun <T> debug(block: (Connection) -> T) = read(owner.debugFile, block)
    private fun <T> listening(block: (Connection) -> T) = read(owner.listeningFile, block)

    override fun stats(): TelemetryStats {
        val r = owner.recorder
        fun size(file: File) = listOf("", "-wal").sumOf { File(file.path + it).length() }
        return TelemetryStats(
            r.produced.get(), r.written.get(), r.dropped.get(), r.failed.get(), r.queued, r.lastWriteMs, r.maxWriteMs,
            size(owner.debugFile), size(owner.listeningFile), owner.cpuShare(), owner.sessionId,
        )
    }

    override fun sessions(limit: Int): TelemetryTable = debug { it.table("SELECT * FROM v_sessions LIMIT ?", limit) }

    override fun events(filter: EventFilter): TelemetryTable {
        val where = ArrayList<String>()
        val values = ArrayList<Any?>()
        fun add(condition: String, vararg value: Any?) { where += condition; values.addAll(value) }
        filter.sessionId?.let { add("session_id = ?", it) }
        filter.playbackId?.let { add("playback_id = ?", it) }
        filter.name?.takeIf(String::isNotBlank)?.let { add("(category = ? OR name LIKE ? || '%')", it, it) }
        if (filter.errorsOnly) add("severity <> 'info'")
        filter.text?.trim()?.takeIf(String::isNotEmpty)?.let {
            add("(name LIKE '%' || ? || '%' OR message LIKE '%' || ? || '%' OR props LIKE '%' || ? || '%')", it, it, it)
        }
        val order = if (filter.newestFirst) "DESC" else "ASC"
        values += filter.limit
        return debug {
            it.query(
                "SELECT local, category, name, severity, screen, player_state, duration_ms, ok, message, props, error_type, stack, origin, window_state, " +
                    "position_ms, playback_id, ui_action_id, session_id, seq FROM events " +
                    (if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")) + " ORDER BY ts_ms $order, seq $order LIMIT ?",
                values,
            )
        }
    }

    override fun series(sessionId: String, metric: String, points: Int): List<Pair<Float, Float>> {
        require(metric in METRICS) { "unknown metric" }
        return debug { c ->
            // One value per slice of time: the average, so that a long session stays light to draw.
            val rows = c.table(
                """WITH s AS (SELECT elapsed_s, $metric AS v, NTILE(?) OVER (ORDER BY ts_ms) AS slice FROM samples WHERE session_id = ? AND $metric IS NOT NULL)
                   SELECT AVG(elapsed_s), AVG(v) FROM s GROUP BY slice ORDER BY slice""", points.coerceIn(10, 5_000), sessionId,
            ).rows
            rows.mapNotNull { (t, v) -> (t?.toFloatOrNull() ?: return@mapNotNull null) to (v?.toFloatOrNull() ?: return@mapNotNull null) }
        }
    }

    override fun views(): List<TelemetryView> = DebugSchema.views.map { (n, v) -> TelemetryView(n, v.first, false) } +
        ListeningSchema.views.map { (n, v) -> TelemetryView(n, v.first, true) }

    /** The connection and the checked name of a view: names come from the two fixed lists only. */
    private fun <T> onView(name: String, block: (Connection, String) -> T): T = when (name) {
        in DebugSchema.views -> debug { block(it, name) }
        in ListeningSchema.views -> listening { block(it, name) }
        else -> throw IllegalArgumentException("unknown table $name")
    }

    override fun view(name: String, limit: Int): TelemetryTable = onView(name) { c, n -> c.table("SELECT * FROM $n LIMIT ?", limit) }

    override fun exportView(name: String): File = File(exports, "$name-${Times.file(System.currentTimeMillis())}.csv").also { file ->
        onView(name) { c, n -> file.outputStream().use { Exports.csv(c, "SELECT * FROM $n", it) } }
    }

    override fun report(sessionId: String?): String = debug { c -> Report(c, sessionId ?: owner.sessionId, stats()).build() }

    override fun export(kind: ExportKind, sessionId: String?): File {
        val stamp = Times.file(System.currentTimeMillis())
        return when (kind) {
            ExportKind.LlmReport -> File(exports, "rapport-llm-$stamp.md").also { it.writeText(report(sessionId)) }
            ExportKind.Csv -> File(exports, "telemetrie-csv-$stamp.zip").also { f -> debug { Exports.zip(it, f, DebugSchema.exported, sessionId, csv = true) } }
            ExportKind.Jsonl -> File(exports, "telemetrie-jsonl-$stamp.zip").also { f -> debug { Exports.zip(it, f, DebugSchema.exported, sessionId, csv = false) } }
            ExportKind.BugBundle -> File(exports, "bug-bundle-$stamp.zip").also { f ->
                val id = sessionId ?: owner.sessionId
                val text = report(id)
                debug { Exports.zip(it, f, DebugSchema.exported, id, csv = false, extra = mapOf("rapport.md" to text, "LISEZMOI.md" to Exports.schemaNotes())) }
            }
            ExportKind.Listening -> File(exports, "ecoutes-$stamp.zip").also { f ->
                listening { Exports.zip(it, f, ListeningSchema.exported + ListeningSchema.views.keys, null, csv = true, extra = mapOf("ecoutes.jsonl" to Exports.jsonl(it, "SELECT * FROM w_listens"))) }
            }
        }
    }

    override fun clear(listeningToo: Boolean) {
        owner.recorder.start()
        owner.recorder.write(Target.Debug, critical = true) { db ->
            (DebugSchema.timed + "playbacks").forEach { db.run("DELETE FROM $it") }
            db.run("DELETE FROM session_details WHERE session_id <> ?", owner.sessionId)
            db.run("DELETE FROM sessions WHERE session_id <> ?", owner.sessionId)
        }
        if (listeningToo) owner.recorder.write(Target.Listening, critical = true) { db -> ListeningSchema.exported.forEach { db.run("DELETE FROM $it") } }
        owner.recorder.flush()
        // The freed pages go back to the disk (a second connection waits for the writer if needed).
        (listOf(owner.debugFile) + if (listeningToo) listOf(owner.listeningFile) else emptyList()).forEach { file ->
            Sql.open(file).use { c -> c.createStatement().use { it.execute("PRAGMA incremental_vacuum"); it.execute("PRAGMA wal_checkpoint(TRUNCATE)") } }
        }
    }

    override fun checkSchema(): List<String> = debug { c ->
        val problems = ArrayList<String>()
        c.table("SELECT DISTINCT name FROM events").rows.map { it[0].orEmpty() }.filter { it !in EventCatalog.byName }
            .forEach { problems += "Événement non documenté : $it" }
        c.table("SELECT DISTINCT e.name, j.key FROM events e, json_each(e.props) j WHERE e.props IS NOT NULL").rows.forEach { (name, key) ->
            val type = EventCatalog.byName[name] ?: return@forEach
            if (key !in type.properties && key !in COMMON) problems += "Propriété non documentée : $name.$key"
        }
        val version = c.table("PRAGMA user_version").rows[0][0]
        if (version != DebugSchema.migrations.size.toString()) problems += "Version du schéma : $version au lieu de ${DebugSchema.migrations.size}"
        c.table("PRAGMA quick_check").rows.map { it[0] }.filter { it != "ok" }.forEach { problems += "Base : $it" }
        problems
    }

    companion object {
        /** Added by [dev.echodesktop.core.telemetry.TelemetryEvent.track]. */
        val COMMON = setOf("title", "artists", "source")
        val METRICS = setOf(
            "cpu_core_pct", "cpu_machine_pct", "system_cpu_pct", "ram_mb", "private_mb", "heap_used_mb", "threads", "handles", "fps", "frame_p95_ms",
            "frame_max_ms", "ui_latency_ms", "net_received_kb_s", "engine_kb_s", "disk_write_kb_s", "disk_read_kb_s", "battery_pct", "power_mw",
            "gc_pause_max_ms", "alloc_mb_s", "tracer_cpu_pct",
        )
    }
}
