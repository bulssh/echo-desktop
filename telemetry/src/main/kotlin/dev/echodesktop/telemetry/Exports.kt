package dev.echodesktop.telemetry

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.File
import java.io.OutputStream
import java.sql.Connection
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** CSV for spreadsheets and JSON lines for scripts and LLMs, written row by row. */
internal object Exports {
    /** Comma-separated UTF-8 with a byte-order mark, so Excel shows the accents. */
    fun csv(c: Connection, sql: String, out: OutputStream, values: List<Any?> = emptyList()) {
        val writer = out.writer().buffered()
        writer.write("\uFEFF")
        c.each(sql, values, onColumns = { writer.write(it.joinToString(",") + "\r\n") }) { row ->
            writer.write(row.joinToString(",") { cell(it) } + "\r\n")
        }
        writer.flush()
    }

    private fun cell(value: Any?): String {
        val text = value?.toString() ?: return ""
        if (value is Number) return text
        // A title starting with = + - @ would be run as a formula by a spreadsheet.
        val safe = if (text.isNotEmpty() && text[0] in "=+-@\t") "'$text" else text
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' || it == ';' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    /** One object per line; the columns holding JSON are nested, not quoted. */
    fun jsonl(c: Connection, sql: String, out: OutputStream, values: List<Any?> = emptyList()) {
        val writer = out.writer().buffered()
        var columns = emptyList<String>()
        c.each(sql, values, onColumns = { columns = it }) { row ->
            val fields = LinkedHashMap<String, Any?>()
            columns.forEachIndexed { i, name -> row[i]?.let { fields[name] = if (name in JSON_COLUMNS) parsed(it.toString()) else it } }
            writer.write(toJson(fields).toString() + "\n")
        }
        writer.flush()
    }

    fun jsonl(c: Connection, sql: String): String = java.io.ByteArrayOutputStream().also { jsonl(c, sql, it) }.toString(Charsets.UTF_8)

    private fun parsed(text: String): Any = runCatching<JsonElement> { Json.parseToJsonElement(text) }.getOrNull() ?: text

    fun zip(c: Connection, target: File, names: List<String>, sessionId: String?, csv: Boolean, extra: Map<String, String> = emptyMap()) {
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            extra.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            names.forEach { name ->
                zip.putNextEntry(ZipEntry(name + if (csv) ".csv" else ".jsonl"))
                val sql = "SELECT * FROM $name" + if (sessionId != null) " WHERE session_id = ?" else ""
                val values = listOfNotNull(sessionId)
                if (csv) csv(c, sql, zip, values) else jsonl(c, sql, zip, values)
                zip.closeEntry()
            }
        }
    }

    /** Explains the files to whoever (or whatever) opens the archive. */
    fun schemaNotes(): String = buildString {
        appendLine("# Télémétrie locale d'Echo Desktop")
        appendLine()
        appendLine("Un fichier `.jsonl` par table, un objet JSON par ligne. Commencer par `rapport.md`.")
        appendLine("Colonnes communes : `ts_ms` (UTC, millisecondes), `local` (ISO 8601), `session_id`, `playback_id`, `track_uid`, `ui_action_id`.")
        appendLine("Les durées finissent par `_ms`, les tailles par `_mb` ou `_bytes`, les pourcentages par `_pct` (`cpu_core_pct` : part d'un cœur).")
        appendLine("Les secrets sont remplacés par `${Redactor.MASK}`.")
        appendLine()
        append(eventTable())
    }

    fun eventTable(): String = buildString {
        appendLine("| Événement | Version | Sens | Propriétés |")
        appendLine("|---|---|---|---|")
        EventCatalog.types.forEach { t -> appendLine("| `${t.name}` | ${t.version} | ${t.description} | ${t.properties.joinToString { "`$it`" }} |") }
    }

    private val JSON_COLUMNS = setOf("props", "json", "properties", "metadata")
}
