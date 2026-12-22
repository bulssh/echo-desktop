package dev.echodesktop.telemetry

import dev.echodesktop.core.telemetry.TelemetryTable
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement

/** Small helpers over JDBC: open with the same settings everywhere, bind, read as text. */
internal object Sql {
    fun open(file: File, readOnly: Boolean = false): Connection {
        val connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
        try {
            connection.createStatement().use {
                if (readOnly) {
                    it.execute("PRAGMA query_only=ON")
                } else {
                    it.execute("PRAGMA auto_vacuum=INCREMENTAL")
                    it.execute("PRAGMA journal_mode=WAL")
                    // A killed process loses nothing already committed; a power cut may lose the last seconds.
                    it.execute("PRAGMA synchronous=NORMAL")
                }
                it.execute("PRAGMA busy_timeout=4000")
                it.execute("PRAGMA cache_size=-2000")
            }
        } catch (e: java.sql.SQLException) {
            // Windows cannot rename a file that is still open (see Recorder.open).
            connection.close()
            throw e
        }
        return connection
    }

    /** Applies the migrations after the version stored in the file; each entry takes it one version up. */
    fun migrate(connection: Connection, migrations: List<String>) {
        val version = connection.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) } }
        check(version <= migrations.size) { "database written by a newer version ($version > ${migrations.size})" }
        for (next in version until migrations.size) {
            connection.autoCommit = false
            try {
                connection.createStatement().use { s ->
                    statements(migrations[next]).forEach { s.execute(it) }
                    s.execute("PRAGMA user_version=${next + 1}")
                }
                connection.commit()
            } catch (e: java.sql.SQLException) {
                connection.rollback()
                throw e
            } finally {
                connection.autoCommit = true
            }
        }
    }

    private fun statements(script: String) = script.lines().filterNot { it.trimStart().startsWith("--") }.joinToString("\n")
        .split(";").map(String::trim).filter(String::isNotEmpty)
}

internal fun PreparedStatement.bind(values: List<Any?>): PreparedStatement = apply {
    values.forEachIndexed { i, v ->
        when (v) {
            null -> setObject(i + 1, null)
            is Boolean -> setInt(i + 1, if (v) 1 else 0)
            is Int -> setInt(i + 1, v)
            is Long -> setLong(i + 1, v)
            is Float -> setDouble(i + 1, v.toDouble())
            is Double -> setDouble(i + 1, v)
            else -> setString(i + 1, v.toString())
        }
    }
}

internal fun Connection.table(sql: String, vararg values: Any?): TelemetryTable = query(sql, values.asList())

internal fun Connection.query(sql: String, values: List<Any?>): TelemetryTable = prepareStatement(sql).use { statement ->
    statement.bind(values).executeQuery().use { rs ->
        val columns = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it) }
        val rows = ArrayList<List<String?>>()
        while (rs.next()) rows += columns.indices.map { rs.getString(it + 1) }
        TelemetryTable(columns, rows)
    }
}

/** Streams a query without keeping its rows in memory (exports). */
internal fun Connection.each(sql: String, values: List<Any?>, onColumns: (List<String>) -> Unit = {}, onRow: (List<Any?>) -> Unit) {
    prepareStatement(sql).use { statement ->
        statement.bind(values).executeQuery().use { rs ->
            val count = rs.metaData.columnCount
            onColumns((1..count).map { rs.metaData.getColumnLabel(it) })
            while (rs.next()) onRow((1..count).map { rs.getObject(it) })
        }
    }
}
