package dev.echodesktop.telemetry

import com.sun.management.GarbageCollectionNotificationInfo
import dev.echodesktop.core.monitor.CpuShare
import dev.echodesktop.core.monitor.Traffic
import dev.echodesktop.core.monitor.ratePerSecond
import dev.echodesktop.core.monitor.systemBusyShare
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.core.telemetry.TelemetrySources
import dev.echodesktop.platformwindows.WindowsResources
import java.io.File
import java.lang.management.BufferPoolMXBean
import java.lang.management.ManagementFactory
import java.lang.management.MemoryPoolMXBean
import java.util.concurrent.atomic.AtomicLong
import javax.management.NotificationEmitter
import javax.management.openmbean.CompositeData

/** One reading, in column order of the `samples` table. */
internal class Sample(val values: LinkedHashMap<String, Any?>) {
    fun number(name: String): Double? = (values[name] as? Number)?.toDouble()
}

/**
 * Reads the counters of the process and the system. Counters that are slow to read or barely
 * change (handles, disk space, power) are read every [SLOW_EVERY] ms and repeated in between.
 */
internal class Sampler(private val dataRoot: File) {
    private val os = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
    private val memory = ManagementFactory.getMemoryMXBean()
    private val threads = ManagementFactory.getThreadMXBean()
    private val allocations = threads as? com.sun.management.ThreadMXBean
    private val classes = ManagementFactory.getClassLoadingMXBean()
    private val gcs = ManagementFactory.getGarbageCollectorMXBeans()
    private val pools = ManagementFactory.getMemoryPoolMXBeans()
    private val metaspace: MemoryPoolMXBean? = pools.firstOrNull { it.name == "Metaspace" }
    private val codeCache = pools.filter { it.name.startsWith("CodeHeap") || it.name == "CodeCache" }
    private val direct = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean::class.java).firstOrNull { it.name == "direct" }
    private val cores = Runtime.getRuntime().availableProcessors()
    private val gcPauseMax = AtomicLong()

    init {
        gcs.forEach { bean ->
            (bean as? NotificationEmitter)?.addNotificationListener({ n, _ ->
                if (n.type == GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION) {
                    val info = GarbageCollectionNotificationInfo.from(n.userData as CompositeData)
                    // Concurrent cycles do not stop the application: only real pauses count.
                    if ("Concurrent" !in info.gcName) gcPauseMax.accumulateAndGet(info.gcInfo.duration, ::maxOf)
                }
            }, null, null)
        }
    }

    private class Counters(
        val wall: Long, val cpu: Long, val received: Long, val sent: Long, val read: Long, val write: Long, val gcCount: Long, val gcMs: Long,
        val allocated: Long, val system: LongArray?, val own: Long,
    )

    private var last: Counters? = null
    private var slowAt = 0L
    private var slow: Map<String, Any?> = emptyMap()
    private var lastThreads: Map<Long, Long> = emptyMap()
    private var lastThreadsWall = 0L

    fun sample(sources: TelemetrySources?, ownNanos: Long, uiLatencyMs: Double?): Sample {
        val io = quietly { WindowsResources.io() }
        val now = Counters(
            wall = System.nanoTime(), cpu = os?.processCpuTime ?: 0, received = Traffic.receivedBytes, sent = Traffic.sentBytes,
            read = io?.readBytes ?: 0, write = io?.writeBytes ?: 0,
            gcCount = gcs.sumOf { it.collectionCount.coerceAtLeast(0) }, gcMs = gcs.sumOf { it.collectionTime.coerceAtLeast(0) },
            allocated = quietly { allocations?.totalThreadAllocatedBytes } ?: 0,
            system = quietly { WindowsResources.systemTimes() }, own = ownNanos,
        )
        val before = last
        last = now
        val dt = if (before == null) 0 else now.wall - before.wall
        val cpu = if (before == null) null else CpuShare.between(before.cpu, now.cpu, dt, cores)
        fun rate(of: (Counters) -> Long) = before?.let { round(ratePerSecond(of(it), of(now), dt) / 1024.0) }
        val mem = quietly { WindowsResources.memory() }
        val heap = memory.heapMemoryUsage
        val frames = Telemetry.frames.drain()
        if (now.wall - slowAt > SLOW_EVERY_NANOS || slow.isEmpty()) {
            slowAt = now.wall
            slow = readSlow()
        }
        val values = linkedMapOf<String, Any?>(
            "cpu_core_pct" to cpu?.let { round(it.ofOneCore * 100.0) },
            "cpu_machine_pct" to cpu?.let { round(it.ofMachine * 100.0) },
            "system_cpu_pct" to before?.system?.let { b -> now.system?.let { systemBusyShare(b, it) } }?.let { round(it * 100.0) },
            "ram_mb" to mb(mem?.workingSet ?: residentElsewhere()),
            "private_mb" to mb(mem?.privateBytes),
            "peak_ram_mb" to mb(mem?.peakWorkingSet),
            "heap_used_mb" to mb(heap.used),
            "heap_committed_mb" to mb(heap.committed),
            "heap_max_mb" to mb(heap.max),
            "non_heap_mb" to mb(memory.nonHeapMemoryUsage.used),
            "metaspace_mb" to mb(metaspace?.usage?.used),
            "code_cache_mb" to mb(codeCache.sumOf { it.usage.used }),
            "direct_mb" to mb(direct?.memoryUsed),
            "classes" to classes.loadedClassCount,
            "alloc_mb_s" to before?.let { round(ratePerSecond(it.allocated, now.allocated, dt) / 1_048_576.0) },
            "gc_count" to before?.let { now.gcCount - it.gcCount },
            "gc_ms" to before?.let { now.gcMs - it.gcMs },
            "gc_pause_max_ms" to gcPauseMax.getAndSet(0),
            "threads" to threads.threadCount,
            "net_received_kb_s" to rate { it.received },
            "net_sent_kb_s" to rate { it.sent },
            "engine_kb_s" to sources?.let { s -> quietly { s.engineRate() }?.let { round(it / 1024.0) } },
            "disk_read_kb_s" to rate { it.read },
            "disk_write_kb_s" to rate { it.write },
            "fps" to if (before == null || frames == null) 0.0 else round(frames.count * 1e9 / dt),
            "frame_p50_ms" to frames?.let { round(it.p50Ms) },
            "frame_p95_ms" to frames?.let { round(it.p95Ms) },
            "frame_max_ms" to frames?.let { round(it.maxMs) },
            "frames_slow" to (frames?.slow ?: 0),
            "ui_latency_ms" to uiLatencyMs?.let(::round),
            "eco_mode" to (sources?.ecoMode?.invoke() ?: false),
            "tracer_cpu_pct" to before?.let { round((now.own - it.own).coerceAtLeast(0) * 100.0 / dt) },
        )
        values.putAll(slow)
        return Sample(values)
    }

    private fun readSlow(): Map<String, Any?> {
        val power = quietly { WindowsResources.powerStatus() }
        val gui = quietly { WindowsResources.guiObjects() }
        return mapOf(
            "handles" to quietly { WindowsResources.handleCount() }, "gdi_objects" to gui?.first, "user_objects" to gui?.second,
            "disk_free_gb" to round(dataRoot.usableSpace / 1_073_741_824.0),
            "on_battery" to power?.onBattery, "battery_pct" to power?.batteryPercent, "windows_saver" to power?.windowsSaverOn,
            "power_mw" to if (power?.batteryPercent == null) null else quietly { WindowsResources.battery() }?.powerMw,
        )
    }

    /** CPU of the busiest threads since the last call, as a percentage of one core; native work comes last. */
    fun busiestThreads(limit: Int = 8): List<Pair<String, Double>> {
        if (!threads.isThreadCpuTimeSupported) return emptyList()
        val wall = System.nanoTime()
        val now = HashMap<Long, Long>()
        threads.allThreadIds.forEach { id -> threads.getThreadCpuTime(id).takeIf { it >= 0 }?.let { now[id] = it } }
        val before = lastThreads
        val dt = wall - lastThreadsWall
        lastThreads = now
        lastThreadsWall = wall
        if (before.isEmpty() || dt <= 0) return emptyList()
        val top = now.map { (id, t) -> id to t - (before[id] ?: 0L) }.filter { it.second * 1000 > dt }.sortedByDescending { it.second }.take(limit)
        val infos = threads.getThreadInfo(top.map { it.first }.toLongArray())
        return top.mapIndexedNotNull { i, (_, t) -> infos[i]?.let { it.threadName to round(t * 100.0 / dt) } }
    }

    fun threadDump(): String = threads.dumpAllThreads(false, false).joinToString("\n") { info ->
        "\"${info.threadName}\" ${info.threadState}\n" + info.stackTrace.take(STACK_DEPTH).joinToString("") { "    at $it\n" }
    }

    private fun residentElsewhere(): Long? = quietly {
        // Linux (tests): resident pages from /proc.
        File("/proc/self/statm").takeIf { it.canRead() }?.readText()?.split(' ')?.getOrNull(1)?.toLongOrNull()?.times(4_096)
    }

    private fun mb(bytes: Long?): Double? = bytes?.takeIf { it >= 0 }?.let { round(it / 1_048_576.0) }
    private fun round(v: Double) = Math.round(v * 100) / 100.0
    private inline fun <T> quietly(read: () -> T?): T? = runCatching(read).getOrNull()

    private companion object {
        const val SLOW_EVERY_NANOS = 10_000_000_000L
        const val STACK_DEPTH = 40
    }
}
