package dev.echodesktop.core.monitor

import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Fixed-size history of the last [capacity] values, oldest first, for the monitor's small charts.
 * Writes come from the sampler thread and reads from the UI: [snapshot] copies under the lock.
 */
class History(val capacity: Int) {
    private val values = FloatArray(capacity)
    private var start = 0
    private var count = 0

    @Synchronized
    fun push(value: Float) {
        val v = if (value.isNaN()) 0f else value
        if (count < capacity) {
            values[(start + count) % capacity] = v
            count++
        } else {
            values[start] = v
            start = (start + 1) % capacity
        }
    }

    @Synchronized
    fun snapshot(): FloatArray = FloatArray(count) { values[(start + it) % capacity] }

    @Synchronized
    fun last(): Float? = if (count == 0) null else values[(start + count - 1) % capacity]

    @Synchronized
    fun max(): Float = (0 until count).maxOfOrNull { values[(start + it) % capacity] } ?: 0f
}

/** Share of the CPU used between two readings, 0..1 of the whole machine and of one core. */
data class CpuShare(val ofMachine: Float, val ofOneCore: Float) {
    companion object {
        val ZERO = CpuShare(0f, 0f)

        fun between(cpuNanosBefore: Long, cpuNanosAfter: Long, wallNanos: Long, cores: Int): CpuShare {
            if (wallNanos <= 0 || cpuNanosAfter < cpuNanosBefore) return ZERO
            val oneCore = (cpuNanosAfter - cpuNanosBefore).toDouble() / wallNanos
            val machine = oneCore / cores.coerceAtLeast(1)
            return CpuShare(machine.toFloat().coerceIn(0f, 1f), oneCore.toFloat().coerceAtLeast(0f))
        }
    }
}

/** Bytes per second between two readings of a growing counter (a counter reset reads as 0). */
fun ratePerSecond(before: Long, after: Long, wallNanos: Long): Long =
    if (wallNanos <= 0 || after < before) 0 else ((after - before) * 1_000_000_000.0 / wallNanos).toLong()

/**
 * Bytes received over HTTP by Echo's own client (pages, covers, audio relayed by the stream proxy).
 * Extensions that open their own connections are not counted.
 */
object Traffic {
    private val received = AtomicLong()
    private val sent = AtomicLong()

    val receivedBytes: Long get() = received.get()
    val sentBytes: Long get() = sent.get()

    fun addReceived(bytes: Long) {
        if (bytes > 0) received.addAndGet(bytes)
    }

    fun addSent(bytes: Long) {
        if (bytes > 0) sent.addAndGet(bytes)
    }
}

/** Short human sizes in the style of Task Manager: 0 o, 812 Ko, 41,3 Mo, 1,25 Go. */
fun formatBytes(bytes: Long, locale: Locale = Locale.getDefault(), french: Boolean = locale.language == "fr"): String {
    val units = if (french) listOf("o", "Ko", "Mo", "Go", "To") else listOf("B", "KB", "MB", "GB", "TB")
    if (bytes < 1024) return "${bytes.coerceAtLeast(0)} ${units[0]}"
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val pattern = when {
        value >= 100 -> "%.0f"
        value >= 10 -> "%.1f"
        else -> "%.2f"
    }
    return String.format(locale, pattern, value) + " " + units[unit]
}

/** A percentage with one decimal under 10 % (3,4 %) and none above (27 %). */
fun formatPercent(share: Float, locale: Locale = Locale.getDefault()): String {
    val p = share * 100
    return if (p < 10) String.format(locale, "%.1f %%", p) else String.format(locale, "%.0f %%", p)
}

/** Durations such as 42 s, 3 min 05 s, 2 h 07 min. */
fun formatDuration(millis: Long): String {
    val s = (millis / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min %02d s".format(s % 60)
        else -> "${s / 3600} h %02d min".format((s % 3600) / 60)
    }
}

/**
 * Busy share of the whole computer between two readings of the system times
 * (idle, kernel with idle included, user), as returned by Windows' GetSystemTimes.
 */
fun systemBusyShare(before: LongArray, after: LongArray): Float? {
    if (before.size < 3 || after.size < 3) return null
    val idle = after[0] - before[0]
    val total = (after[1] - before[1]) + (after[2] - before[2])
    if (total <= 0 || idle < 0) return null
    return ((total - idle).toDouble() / total).toFloat().coerceIn(0f, 1f)
}
