package dev.echodesktop.telemetry

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** ISO 8601 with milliseconds: spreadsheets, SQL and people all read it. */
internal object Times {
    private val localFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX")
    private val utcFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
    private val fileFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    fun local(ms: Long): String = localFormat.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    fun utc(ms: Long): String = utcFormat.format(Instant.ofEpochMilli(ms))
    fun file(ms: Long): String = fileFormat.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
}
