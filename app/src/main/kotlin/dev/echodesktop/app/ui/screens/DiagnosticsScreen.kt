package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.components.ConfirmButton
import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.onTheme
import dev.echodesktop.app.ui.components.EchoField
import dev.echodesktop.app.ui.components.EchoSwitch
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.SecondaryButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.telemetry.EventFilter
import dev.echodesktop.core.telemetry.ExportKind
import dev.echodesktop.core.telemetry.TelemetryConsole
import dev.echodesktop.core.telemetry.TelemetryStats
import dev.echodesktop.core.telemetry.TelemetryTable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File

internal enum class DiagnosticsTab(val label: String) {
    Overview("Overview"), Timeline("Timeline"), Graphs("Graphs"), Errors("Errors"), Tables("Tables"), Listening("Listening"),
}

private const val REFRESH_MS = 2_000L
private const val TRACE_MS = 30 * 60_000L

/** Reads [block] off the interface thread again each time a key changes; the previous value stays meanwhile. */
@Composable
private fun <T> loaded(initial: T, vararg keys: Any?, block: () -> T): T {
    var value by remember { mutableStateOf(initial) }
    LaunchedEffect(*keys) {
        value = withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                org.slf4j.LoggerFactory.getLogger("dev.echodesktop.app.ui.Diagnostics").warn("Cannot read the telemetry", e)
                initial
            }
        }
    }
    return value
}

/** Local debug telemetry: sessions, timeline, graphs, errors, tables and exports. */
@Composable
fun DiagnosticsScreen(console: TelemetryConsole) = DiagnosticsPage(console, DiagnosticsTab.Overview)

@Composable
internal fun DiagnosticsPage(console: TelemetryConsole, opened: DiagnosticsTab) {
    var tab by remember { mutableStateOf(opened) }
    var version by remember { mutableIntStateOf(0) }
    val stats = loaded<TelemetryStats?>(null, version) { console.stats() }
    val sessions = loaded(TelemetryTable.Empty, version) { console.sessions() }
    var session by remember { mutableStateOf<String?>(null) }
    // Switched off since the launch, the current session is empty: the last recorded one is shown.
    val recorded = sessions.rows.indices.map { sessions.value(it, "session_id") }
    val shown = session ?: stats?.sessionId?.takeIf { it in recorded } ?: recorded.firstOrNull()
    LaunchedEffect(Unit) { while (true) { delay(REFRESH_MS); version++ } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
    val compact = maxWidth < 700.dp || maxHeight < 480.dp
    Column(Modifier.fillMaxSize().padding(horizontal = if (compact) 16.dp else 28.dp, vertical = if (compact) 8.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp)) {
        Column {
            Text(tr("Diagnostics › Telemetry"), style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium)
            if (!compact) Text(tr("Recorded on this computer only. Nothing is sent."), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        ExportRow(console, shown, compact)
        Strip(compact) {
            DiagnosticsTab.entries.forEach { t -> ChoiceChip(tab == t, onClick = { tab = t }, label = { Text(tr(t.label)) }) }
            if (tab != DiagnosticsTab.Tables && tab != DiagnosticsTab.Listening) SessionPicker(sessions, shown, stats?.sessionId) { session = it }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                DiagnosticsTab.Overview -> Overview(console, stats, sessions) { version++ }
                DiagnosticsTab.Timeline -> Timeline(console, shown, version, compact, errorsOnly = false)
                DiagnosticsTab.Errors -> Timeline(console, shown, version, compact, errorsOnly = true)
                DiagnosticsTab.Graphs -> Graphs(console, shown, version)
                DiagnosticsTab.Tables -> Tables(console, compact, listening = false)
                DiagnosticsTab.Listening -> Tables(console, compact, listening = true)
            }
        }
    }
    }
}

private fun show(file: File) {
    runCatching {
        val desktop = Desktop.getDesktop()
        if (file.isFile && desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) desktop.browseFileDirectory(file)
        else desktop.open(if (file.isDirectory) file else file.parentFile)
    }
}

@Composable
private fun ExportRow(console: TelemetryConsole, session: String?, compact: Boolean) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    fun run(block: () -> File) {
        busy = true
        scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching(block) }
            file = done.getOrNull()
            result = done.fold({ it.name }, { tr("Export failed: {}", it.message) })
            busy = false
        }
    }
    Strip(compact) {
        Button(enabled = !busy, onClick = {
            run {
                console.export(ExportKind.LlmReport, session).also { f ->
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(f.readText()), null)
                }
            }
        }) { Text(tr("Copy the report for an LLM")) }
        listOf(
            "Bug bundle" to ExportKind.BugBundle, "CSV" to ExportKind.Csv, "JSONL" to ExportKind.Jsonl, "Listening history" to ExportKind.Listening,
        ).forEach { (label, kind) ->
            // CSV and JSONL hold every session; the bundle is about the one shown.
            SecondaryButton(enabled = !busy, onClick = { run { console.export(kind, session.takeIf { kind == ExportKind.BugBundle }) } }) { Text(tr(label)) }
        }
        SecondaryButton(onClick = { show(console.folder) }) { Text(tr("Open folder")) }
        result?.let { text ->
            Text(text, fontSize = TextSize.Small, color = if (file == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            file?.let { f -> TextButton(onClick = { show(f) }) { Text(tr("Show file")) } }
        }
    }
}

@Composable
private fun SessionPicker(sessions: TelemetryTable, shown: String?, current: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun name(row: Int) = sessions.value(row, "started_local").orEmpty().take(16).replace('T', ' ') + " · " + sessions.value(row, "app_version").orEmpty()
    val row = sessions.rows.indices.firstOrNull { sessions.value(it, "session_id") == shown }
    Box {
        SecondaryButton(onClick = { open = true }) {
            Text(if (shown == current) tr("This session") else row?.let(::name) ?: "–", maxLines = 1)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
            sessions.rows.indices.forEach { i ->
                val id = sessions.value(i, "session_id")
                DropdownMenuItem(
                    text = { MenuText((if (id == current) tr("This session") + " · " else "") + name(i) + " · " + sessions.value(i, "minutes") + " min") },
                    onClick = { open = false; onSelect(if (id == current) null else id) },
                )
            }
        }
    }
}

private fun megabytes(bytes: Long) = short(bytes / 1_048_576f) + " MB"

@Composable
private fun Overview(console: TelemetryConsole, stats: TelemetryStats?, sessions: TelemetryTable, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    val settings by console.settings.collectAsState()
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    fun update(change: () -> Unit) { scope.launch(Dispatchers.IO) { change(); onChanged() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (stats != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val w = Modifier.width(168.dp)
                Figure(tr("Written"), stats.written.toString(), w)
                Figure(tr("Dropped"), stats.dropped.toString(), w, alert = stats.dropped > 0)
                Figure(tr("Waiting"), stats.queued.toString(), w)
                Figure(tr("Last / longest write"), "${short(stats.lastWriteMs.toFloat())} / ${short(stats.maxWriteMs.toFloat())} ms", w)
                Figure(tr("Recorder CPU"), String.format(java.util.Locale.getDefault(), "%.2f %%", stats.cpuShare * 100), w)
                Figure(tr("Journal"), megabytes(stats.databaseBytes), w)
                Figure(tr("Listening history"), megabytes(stats.listeningBytes), w)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            TelemetrySwitch(console)
            Option(tr("Record the debug journal"), tr("Events, measurements and logs, kept {} days, {} MB at most", settings.retentionDays, settings.maxSizeMb), settings.recording, settings.enabled) { on ->
                update { console.update(settings.copy(recording = on)) }
            }
            Option(tr("Record the listening history"), tr("Kept without limit, apart from the journal, for a future Wrapped"), settings.listening, settings.enabled) { on ->
                update { console.update(settings.copy(listening = on)) }
            }
            Option(tr("Detailed trace for 30 minutes"), tr("Measures four times a second and records very frequent events"), settings.traceUntilMs > System.currentTimeMillis(), settings.enabled) { on ->
                update { console.update(settings.copy(traceUntilMs = if (on) System.currentTimeMillis() + TRACE_MS else 0)) }
            }
            var label by remember { mutableStateOf(settings.experiment) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EchoField(label, onValueChange = { label = it.take(80) }, singleLine = true, label = { Text(tr("Experiment label")) }, modifier = Modifier.widthIn(max = 320.dp).weight(1f, fill = false))
                TextButton(enabled = label != settings.experiment, onClick = { update { console.update(settings.copy(experiment = label)) } }) { Text(tr("Apply")) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(onClick = { confirm = false }) { Text(tr("Clear the journal")) }
            SecondaryButton(onClick = { confirm = true }) { Text(tr("Clear everything, listening history included")) }
        }
        Text(tr("Sessions"), style = MaterialTheme.typography.titleMedium)
        DataTable(sessions, Modifier.fillMaxWidth().height(320.dp))
    }
    confirm?.let { everything ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(tr(if (everything) "Clear everything, listening history included" else "Clear the journal")) },
            text = {
                Text(
                    tr(if (everything) "The debug journal and the listening history are deleted for good. Files already exported are kept."
                    else "The events, measurements and logs are deleted. The listening history and the files already exported are kept."),
                )
            },
            confirmButton = { ConfirmButton(onClick = { confirm = null; update { console.clear(listeningToo = everything) } }) { Text(tr("Delete")) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(tr("Cancel")) } },
        )
    }
}

/** The general switch, also on the settings page. Takes effect at once and is remembered. */
@Composable
internal fun TelemetrySwitch(console: TelemetryConsole) {
    val scope = rememberCoroutineScope()
    val settings by console.settings.collectAsState()
    Option(
        tr("Local telemetry"),
        tr("Records what Echo does, its performance and your listening, on this computer only. Off: nothing more is recorded, and what already is stays available."),
        settings.enabled,
    ) { on -> scope.launch(Dispatchers.IO) { console.update(console.settings.value.copy(enabled = on)) } }
}

@Composable
private fun Option(title: String, summary: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(dev.echodesktop.app.ui.Corners.Item).clickable(enabled) { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        EchoSwitch(checked, onCheckedChange = onChange, enabled = enabled)
    }
}

private val CATEGORIES = listOf("app", "ui", "playback", "queue", "search", "feed", "extension", "network", "download", "settings", "preference", "system", "error", "tracer")

@Composable
private fun Timeline(console: TelemetryConsole, session: String?, version: Int, compact: Boolean, errorsOnly: Boolean) {
    var category by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var live by remember { mutableStateOf(true) }
    var opened by remember { mutableStateOf<String?>(null) }
    // Frozen while an event is being read, so that the list does not move under the pointer.
    val tick = if (live && opened == null) version else 0
    val events = loaded(TelemetryTable.Empty, session, category, text, errorsOnly, tick) {
        console.events(EventFilter(sessionId = session, name = category, text = text, errorsOnly = errorsOnly))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Strip(compact) {
            EchoField(text, onValueChange = { text = it }, singleLine = true, label = { Text(tr("Filter")) }, modifier = Modifier.width(220.dp))
            ChoiceChip(live, onClick = { live = !live }, label = { Text(tr("Live")) })
            if (!errorsOnly) CATEGORIES.forEach { c -> ChoiceChip(category == c, onClick = { category = if (category == c) null else c }, label = { Text(c) }) }
        }
        if (events.rows.isEmpty()) {
            Text(tr(if (errorsOnly) "No error in this session" else "Nothing recorded yet"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(14.dp))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(events.rows, key = { row -> row[events.columns.indexOf("session_id")] + "/" + row[events.columns.indexOf("seq")] }) { row ->
                val id = row[events.columns.indexOf("seq")]
                EventRow(events.columns, row, opened == id) { opened = if (opened == id) null else id }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun EventRow(columns: List<String>, row: List<String?>, open: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    fun value(name: String) = row[columns.indexOf(name)]
    Column(Modifier.fillMaxWidth().clip(dev.echodesktop.app.ui.Corners.Item).clickable(onClick = onToggle).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(value("local").orEmpty().drop(11).take(12), fontSize = TextSize.Small, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant)
            Box(
                Modifier.size(7.dp).clip(CircleShape)
                    .background(when (value("severity")) { "error" -> colors.error; "warning" -> Color(0xFFE5B567); else -> colors.outline }),
            )
            Text(value("name").orEmpty(), fontSize = TextSize.Detail, fontFamily = FontFamily.Monospace, color = colors.primary, maxLines = 1)
            value("duration_ms")?.let { Text("$it ms", fontSize = TextSize.Small, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant, maxLines = 1) }
            Text((value("message") ?: value("props")).orEmpty().replace('\n', ' '), fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        if (open) {
            SelectionContainer {
                Text(
                    columns.indices.filter { row[it] != null }.joinToString("\n") { "${columns[it]}: ${row[it]}" },
                    fontSize = TextSize.Small, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                )
            }
        }
    }
}

private class Metric(val column: String, val title: String, val unit: String, val color: Color)

private val METRICS = listOf(
    Metric("cpu_core_pct", "Processor (share of one core)", "%", Color(0xFF7FB2FF)),
    Metric("ram_mb", "Memory", "MB", Color(0xFFB794F6)),
    Metric("heap_used_mb", "Java heap", "MB", Color(0xFFB794F6)),
    Metric("fps", "Frames drawn per second", "", Color(0xFF7BD88F)),
    Metric("frame_p95_ms", "Frame drawing time (95 %)", "ms", Color(0xFF7BD88F)),
    Metric("ui_latency_ms", "Interface response time", "ms", Color(0xFF7BD88F)),
    Metric("net_received_kb_s", "Network received", "KB/s", Color(0xFF5ED3E5)),
    Metric("disk_write_kb_s", "Disk writes", "KB/s", Color(0xFFE5B567)),
    Metric("power_mw", "Battery power (negative: discharging)", "mW", Color(0xFFE5B567)),
    Metric("battery_pct", "Battery level", "%", Color(0xFFE5B567)),
    Metric("threads", "Threads", "", Color(0xFF9AA4B2)),
    Metric("tracer_cpu_pct", "Recorder CPU", "%", Color(0xFF9AA4B2)),
)

@Composable
private fun Graphs(console: TelemetryConsole, session: String?, version: Int) {
    // Every fifth refresh: a graph of minutes does not need more.
    val series = loaded(emptyMap(), session, version / 5) {
        if (session == null) emptyMap() else METRICS.associate { it.column to console.series(session, it.column) }
    }
    LazyVerticalGrid(
        GridCells.Adaptive(330.dp), Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // A desktop without a battery has no energy readings: those graphs are left out.
        items(METRICS.filter { it.column == "cpu_core_pct" || !series[it.column].isNullOrEmpty() }) { m ->
            SeriesCard(tr(m.title), m.unit, series[m.column].orEmpty(), m.color.onTheme())
        }
    }
}

@Composable
private fun Tables(console: TelemetryConsole, compact: Boolean, listening: Boolean) {
    val scope = rememberCoroutineScope()
    val views = remember(listening) { console.views().filter { it.listening == listening } }
    var selected by remember(listening) { mutableStateOf(views.first()) }
    var exported by remember(selected) { mutableStateOf<File?>(null) }
    val table = loaded(TelemetryTable.Empty, selected.name) { console.view(selected.name) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Strip(compact) {
            views.forEach { v -> ChoiceChip(selected == v, onClick = { selected = v }, label = { Text(v.name.substringAfter('_')) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(selected.description, fontSize = TextSize.Detail, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            exported?.let { f -> TextButton(onClick = { show(f) }) { Text(tr("Show file")) } }
            SecondaryButton(onClick = { val name = selected.name; scope.launch { exported = withContext(Dispatchers.IO) { runCatching { console.exportView(name) }.getOrNull() } } }) {
                Text(tr("Export this table (CSV)"))
            }
        }
        DataTable(table, Modifier.fillMaxWidth().weight(1f))
    }
}
