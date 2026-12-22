package dev.echodesktop.core.telemetry

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.io.File

/** Options of the recorder, saved in `dev-telemetry/config.json`. */
@Serializable
data class TelemetrySettings(
    /** The switch of the settings page: off stops everything, what is already recorded stays readable. */
    val enabled: Boolean = true,
    /** Debug journal (events, samples, logs). */
    val recording: Boolean = true,
    /** Listening registry for the future Wrapped; independent from [recording]. */
    val listening: Boolean = true,
    /** Detailed trace mode until this time (epoch ms); 0 = off. */
    val traceUntilMs: Long = 0,
    val sampleMs: Long = 1_000,
    val hiddenSampleMs: Long = 5_000,
    val heartbeatMs: Long = 5_000,
    val retentionDays: Int = 30,
    val maxSizeMb: Int = 500,
    /** Free label copied on every event, to compare two set-ups. */
    val experiment: String = "",
) {
    val journal: Boolean get() = enabled && recording
    val registry: Boolean get() = enabled && listening
    val active: Boolean get() = journal || registry

    fun clamped() = copy(
        sampleMs = sampleMs.coerceIn(250, 60_000),
        hiddenSampleMs = hiddenSampleMs.coerceIn(1_000, 300_000),
        heartbeatMs = heartbeatMs.coerceIn(1_000, 60_000),
        retentionDays = retentionDays.coerceIn(1, 3_650),
        maxSizeMb = maxSizeMb.coerceIn(20, 20_000),
        experiment = experiment.take(80),
    )
}

/** What the recorder did and what it cost since the application started. */
data class TelemetryStats(
    val produced: Long,
    val written: Long,
    val dropped: Long,
    val failed: Long,
    val queued: Int,
    val lastWriteMs: Double,
    val maxWriteMs: Double,
    val databaseBytes: Long,
    val listeningBytes: Long,
    /** CPU of the recorder's own threads, as a share of one core. */
    val cpuShare: Double,
    val sessionId: String,
)

/** A query result, ready to show or export: every value is already text. */
data class TelemetryTable(val columns: List<String>, val rows: List<List<String?>>) {
    fun value(row: Int, column: String): String? = columns.indexOf(column).takeIf { it >= 0 }?.let { rows[row][it] }

    companion object {
        val Empty = TelemetryTable(emptyList(), emptyList())
    }
}

data class EventFilter(
    val sessionId: String? = null,
    /** Category ("playback") or start of a name ("playback.seek"). */
    val name: String? = null,
    /** Searched in the name, the message and the properties. */
    val text: String? = null,
    val errorsOnly: Boolean = false,
    val playbackId: String? = null,
    val limit: Int = 300,
    val newestFirst: Boolean = true,
)

enum class ExportKind {
    /** Markdown summary of one session, short enough to paste in a chat with an LLM. */
    LlmReport,

    /** ZIP: report, events, samples, logs, snapshots and configuration of one session. */
    BugBundle,

    /** ZIP with one CSV file per table (opens in Excel). */
    Csv,

    /** ZIP with one JSON object per line and per table. */
    Jsonl,

    /** ZIP with the listening registry (CSV and JSON), for a Wrapped. */
    Listening,
}

/** Reads, exports and clears what was recorded. Every method may block: never call it on the UI thread. */
interface TelemetryConsole {
    val settings: StateFlow<TelemetrySettings>
    val folder: File
    fun update(settings: TelemetrySettings)
    fun stats(): TelemetryStats

    fun sessions(limit: Int = 100): TelemetryTable
    fun events(filter: EventFilter): TelemetryTable

    /** Time (seconds since the start of the session) and value, at most [points] points. */
    fun series(sessionId: String, metric: String, points: Int = 600): List<Pair<Float, Float>>

    /** Ready-made tables, by name, with a short description. The first list is the debug journal, the second the registry. */
    fun views(): List<TelemetryView>
    fun view(name: String, limit: Int = 500): TelemetryTable

    /** Writes a file in the exports folder. [sessionId] null = every session (tables) or the current one (report). */
    fun export(kind: ExportKind, sessionId: String? = null): File
    fun exportView(name: String): File
    fun report(sessionId: String? = null): String

    /** Clears the debug journal. The listening registry is kept unless [listeningToo]. */
    fun clear(listeningToo: Boolean = false)

    /** Differences between what is recorded and the documented schema; empty when everything conforms. */
    fun checkSchema(): List<String>
}

data class TelemetryView(val name: String, val description: String, val listening: Boolean)
