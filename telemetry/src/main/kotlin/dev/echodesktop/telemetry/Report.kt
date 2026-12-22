package dev.echodesktop.telemetry

import dev.echodesktop.core.telemetry.TelemetryStats
import dev.echodesktop.core.telemetry.TelemetryTable
import java.sql.Connection

/**
 * One session as Markdown tables, compact enough to paste in a conversation with an LLM: the
 * environment, what was slow or failed, the playbacks, the costs and the timeline.
 */
internal class Report(private val c: Connection, private val id: String, private val stats: TelemetryStats) {
    fun build(): String = buildString {
        val session = c.table("SELECT * FROM v_sessions WHERE session_id=?", id)
        appendLine("# Echo Desktop : session $id")
        appendLine()
        if (session.rows.isEmpty()) {
            appendLine("Aucune donnée pour cette session.")
            return@buildString
        }
        appendLine("Données locales, secrets masqués. Durées en ms, `cpu_core_pct` = part d'un cœur.")
        appendLine()
        appendLine("## Résumé")
        session.columns.forEachIndexed { i, name -> session.rows[0][i]?.let { appendLine("- $name : $it") } }
        appendLine("- traceur : ${stats.written} écritures, ${stats.dropped} perdues, ${"%.2f".format(stats.cpuShare * 100)} % d'un cœur, écriture la plus longue ${"%.0f".format(stats.maxWriteMs)} ms")
        details("machine", "Machine")
        details("settings", "Réglages")
        section("Démarrage", "SELECT json_extract(props,'$.step') AS etape, duration_ms AS ms FROM events WHERE session_id=? AND name='app.startup_step' ORDER BY duration_ms")
        section("Erreurs et avertissements", """SELECT local, name, severity, screen, playback_id, COALESCE(message, json_extract(props,'$.error')) AS message, error_type
            FROM events WHERE session_id=? AND severity<>'info' ORDER BY seq DESC LIMIT 40""")
        stacks()
        section("Lectures", """SELECT local, title, artists, source, mode, start_reason, end_reason, listened_ms, duration_ms, first_sound_ms, stalls, retries, errors, last_error, codec, bitrate_kbps
            FROM playbacks WHERE session_id=? ORDER BY started_ms DESC LIMIT 60""")
        section("Coût par écran", """SELECT screen, window_state, features, player_state, COUNT(*) AS mesures, ROUND(AVG(cpu_core_pct),1) AS cpu_core_pct,
            ROUND(MAX(cpu_core_pct),1) AS cpu_max, ROUND(AVG(ram_mb)) AS ram_mb, ROUND(AVG(fps),1) AS fps, ROUND(AVG(frame_p95_ms),1) AS frame_p95_ms
            FROM samples WHERE session_id=? GROUP BY 1,2,3,4 ORDER BY 5 DESC LIMIT 25""")
        section("Fils d'exécution les plus actifs", """SELECT thread, ROUND(AVG(cpu_core_pct),2) AS cpu_core_pct, ROUND(MAX(cpu_core_pct),1) AS max, COUNT(*) AS mesures
            FROM thread_samples WHERE session_id=? GROUP BY 1 ORDER BY SUM(cpu_core_pct) DESC LIMIT 12""")
        section("Extensions", """SELECT json_extract(props,'$.extension') AS extension, json_extract(props,'$.operation') AS operation, COUNT(*) AS appels, SUM(ok=0) AS echecs,
            ROUND(AVG(duration_ms)) AS moyenne_ms, MAX(duration_ms) AS max_ms FROM events WHERE session_id=? AND name='extension.call' GROUP BY 1,2 ORDER BY 3 DESC LIMIT 25""")
        section("Réseau", """SELECT json_extract(props,'$.host') AS hote, COUNT(*) AS requetes, SUM(ok=0) AS echecs, ROUND(AVG(duration_ms)) AS moyenne_ms, MAX(duration_ms) AS max_ms,
            ROUND(SUM(json_extract(props,'$.received_bytes'))/1048576.0,2) AS recu_mo FROM events WHERE session_id=? AND name='network.request' GROUP BY 1 ORDER BY 2 DESC LIMIT 20""")
        section("Instantanés (texte complet dans l'archive)", "SELECT local, reason, playback_id, LENGTH(content) AS taille FROM snapshots WHERE session_id=? ORDER BY ts_ms DESC LIMIT 15")
        section("Journal : avertissements et erreurs", """SELECT local, source, level, logger, message FROM logs WHERE session_id=? AND level IN ('WARN','ERROR','warn','error','fatal')
            ORDER BY ts_ms DESC LIMIT 40""")
        section("Chronologie (les $TIMELINE derniers événements, du plus ancien au plus récent)", """SELECT heure, name, screen, ms, message, props FROM (SELECT ts_ms, seq, substr(local,12,12) AS heure, name, screen, duration_ms AS ms, message, props
            FROM events WHERE session_id=? AND name NOT IN ('network.request','extension.call','app.startup_step') ORDER BY ts_ms DESC, seq DESC LIMIT $TIMELINE) ORDER BY ts_ms, seq""")
    }

    private fun StringBuilder.details(kind: String, title: String) {
        val json = c.table("SELECT json FROM session_details WHERE session_id=? AND kind=?", id, kind).rows.firstOrNull()?.get(0) ?: return
        appendLine()
        appendLine("## $title")
        appendLine("```json")
        appendLine(json.take(MAX_DETAILS))
        appendLine("```")
    }

    private fun StringBuilder.stacks() {
        val rows = c.table("SELECT name, error_type, stack, COUNT(*) FROM events WHERE session_id=? AND stack IS NOT NULL GROUP BY name, error_type, message ORDER BY MAX(seq) DESC LIMIT 5", id).rows
        if (rows.isEmpty()) return
        appendLine()
        appendLine("## Piles d'appels (une par erreur différente)")
        rows.forEach { (name, type, stack, times) ->
            appendLine()
            appendLine("$name, $type, $times fois")
            appendLine("```")
            appendLine(stack.orEmpty().lines().take(STACK_LINES).joinToString("\n"))
            appendLine("```")
        }
    }

    private fun StringBuilder.section(title: String, sql: String) {
        val table = c.table(sql, id)
        if (table.rows.isEmpty()) return
        appendLine()
        appendLine("## $title")
        append(markdown(table))
    }

    companion object {
        private const val TIMELINE = 200
        private const val MAX_DETAILS = 6_000
        private const val STACK_LINES = 25
        private const val MAX_CELL = 180

        fun markdown(table: TelemetryTable): String = buildString {
            appendLine("| " + table.columns.joinToString(" | ") + " |")
            appendLine("|" + "---|".repeat(table.columns.size))
            table.rows.forEach { row ->
                appendLine("| " + row.joinToString(" | ") { it.orEmpty().take(MAX_CELL).replace("|", "\\|").replace('\n', ' ').replace('\r', ' ') } + " |")
            }
        }
    }
}
