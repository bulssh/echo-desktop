package dev.echodesktop.app.monitor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.echodesktop.core.monitor.CpuShare
import dev.echodesktop.core.monitor.History
import dev.echodesktop.core.monitor.Traffic
import dev.echodesktop.core.monitor.ratePerSecond
import dev.echodesktop.core.monitor.systemBusyShare
import dev.echodesktop.platformwindows.WindowsResources
import java.lang.management.BufferPoolMXBean
import java.lang.management.ManagementFactory

/** One reading of Echo's resource use. Sizes in bytes, rates in bytes per second. */
data class ResourceSample(
    val cpu: CpuShare,
    /** CPU use of the whole computer, 0..1; read only while the detail panel is open. */
    val systemCpu: Float?,
    val workingSet: Long?,
    val peakWorkingSet: Long?,
    val privateBytes: Long?,
    val heapUsed: Long,
    val heapCommitted: Long,
    val heapMax: Long,
    val nonHeap: Long,
    val direct: Long,
    val threads: Int,
    val handles: Int?,
    val gcCount: Long,
    val gcMillis: Long,
    /** Echo's HTTP client plus the audio engine's own downloads. */
    val netRate: Long,
    val netTotal: Long,
    /** Bytes sent by Echo's HTTP client (requests). */
    val sentRate: Long,
    val sentTotal: Long,
    val readRate: Long,
    val writeRate: Long,
    val readTotal: Long?,
    val writeTotal: Long?,
    val uptimeMs: Long,
) {
    /** Physical memory used: Windows working set, or the JVM's own memory elsewhere. */
    val ram: Long get() = workingSet ?: (heapUsed + nonHeap + direct)
}

/** CPU use of one Java thread over the last interval, as a share of one core. */
data class ThreadUse(val name: String, val share: Float)

/**
 * Reads Echo's resource use for the top-bar monitor. A compact reading (every 2 s, 5 s in
 * energy saver mode, only while the window shows) costs a few cheap kernel and JVM counters;
 * per-thread CPU, whole-PC CPU and engine details are read only while the detail panel is open.
 * The monitor measures its own cost ([ownShare]).
 */
object ResourceSampler {
    const val HISTORY = 60

    val cpu = History(HISTORY)
    val ram = History(HISTORY)
    val net = History(HISTORY)
    val netUp = History(HISTORY)
    val diskRead = History(HISTORY)
    val diskWrite = History(HISTORY)

    /** Observed by Compose: every new reading recomposes the monitor (and only it). */
    var latest by mutableStateOf<ResourceSample?>(null)
        private set
    var busiestThreads by mutableStateOf<List<ThreadUse>>(emptyList())
        private set
    var engine by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set

    private val os = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
    private val memory = ManagementFactory.getMemoryMXBean()
    private val threadBean = ManagementFactory.getThreadMXBean()
    private val runtime = ManagementFactory.getRuntimeMXBean()
    private val gcs = ManagementFactory.getGarbageCollectorMXBeans()
    private val directPool = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean::class.java).firstOrNull { it.name == "direct" }
    private val cores = Runtime.getRuntime().availableProcessors()

    private var lastWall = 0L
    private var lastCpu = 0L
    private var lastNet = 0L
    private var lastSent = 0L
    private var lastRead = 0L
    private var lastWrite = 0L
    private var lastGcCount = 0L
    private var lastGcMillis = 0L
    private var lastThreadTimes: Map<Long, Long> = emptyMap()
    private var lastSystemTimes: LongArray? = null
    /** Bytes downloaded by the audio engine, integrated from its rate. */
    private var engineBytes = 0.0

    private var ownNanos = 0L
    private var firstWall = 0L

    /** CPU spent by the monitor itself since its first reading, as a share of one core. */
    val ownShare: Float
        @Synchronized get() {
            val wall = System.nanoTime() - firstWall
            return if (firstWall == 0L || wall <= 0) 0f else (ownNanos.toDouble() / wall).toFloat()
        }

    @Synchronized
    fun sample(
        detailed: Boolean,
        engineDetails: (() -> List<Pair<String, String>>)? = null,
        engineRate: (() -> Long?)? = null,
    ) {
        val ownStart = runCatching { threadBean.currentThreadCpuTime }.getOrDefault(0L)
        val wall = System.nanoTime()
        val cpuTime = os?.processCpuTime ?: 0L
        val mem = runCatching { WindowsResources.memory() }.getOrNull()
        val io = runCatching { WindowsResources.io() }.getOrNull()
        val heap = memory.heapMemoryUsage
        val engineNow = engineRate?.let { runCatching { it() }.getOrNull() } ?: 0L
        if (lastWall != 0L) engineBytes += engineNow * ((wall - lastWall) / 1e9)
        val net = Traffic.receivedBytes + engineBytes.toLong()
        val sent = Traffic.sentBytes
        val systemTimes = if (detailed) runCatching { WindowsResources.systemTimes() }.getOrNull() else null
        val gcCount = gcs.sumOf { it.collectionCount.coerceAtLeast(0) }
        val gcMillis = gcs.sumOf { it.collectionTime.coerceAtLeast(0) }
        val first = lastWall == 0L
        val dt = wall - lastWall
        val read = io?.readBytes ?: 0L
        val write = io?.writeBytes ?: 0L

        val sample = ResourceSample(
            cpu = if (first) CpuShare.ZERO else CpuShare.between(lastCpu, cpuTime, dt, cores),
            systemCpu = if (!detailed) null else {
                lastSystemTimes?.let { before -> systemTimes?.let { systemBusyShare(before, it) } }
                    ?: os?.cpuLoad?.takeIf { it > 0 }?.toFloat()
            },
            workingSet = mem?.workingSet,
            peakWorkingSet = mem?.peakWorkingSet,
            privateBytes = mem?.privateBytes,
            heapUsed = heap.used,
            heapCommitted = heap.committed,
            heapMax = heap.max,
            nonHeap = memory.nonHeapMemoryUsage.used,
            direct = directPool?.memoryUsed ?: 0L,
            threads = threadBean.threadCount,
            handles = if (detailed) runCatching { WindowsResources.handleCount() }.getOrNull() else latest?.handles,
            gcCount = if (first) 0 else gcCount - lastGcCount,
            gcMillis = if (first) 0 else gcMillis - lastGcMillis,
            netRate = if (first) 0 else ratePerSecond(lastNet, net, dt),
            netTotal = net,
            sentRate = if (first) 0 else ratePerSecond(lastSent, sent, dt),
            sentTotal = sent,
            readRate = if (first) 0 else ratePerSecond(lastRead, read, dt),
            writeRate = if (first) 0 else ratePerSecond(lastWrite, write, dt),
            readTotal = io?.readBytes,
            writeTotal = io?.writeBytes,
            uptimeMs = runtime.uptime,
        )
        if (!first) {
            cpu.push(sample.cpu.ofMachine)
            ram.push(sample.ram.toFloat())
            this.net.push(sample.netRate.toFloat())
            netUp.push(sample.sentRate.toFloat())
            diskRead.push(sample.readRate.toFloat())
            diskWrite.push(sample.writeRate.toFloat())
        }
        busiestThreads = if (detailed) threadUse(dt, cpuTime - lastCpu, first) else { lastThreadTimes = emptyMap(); emptyList() }
        engine = if (detailed && engineDetails != null) runCatching { engineDetails() }.getOrDefault(emptyList()) else emptyList()

        lastSystemTimes = systemTimes
        lastWall = wall
        lastCpu = cpuTime
        lastNet = net
        lastSent = sent
        lastRead = read
        lastWrite = write
        lastGcCount = gcCount
        lastGcMillis = gcMillis
        latest = sample

        if (firstWall == 0L) firstWall = wall
        ownNanos += (runCatching { threadBean.currentThreadCpuTime }.getOrDefault(0L) - ownStart).coerceAtLeast(0)
    }

    /** Busiest Java threads, plus the native work (audio engine, graphics driver) as the rest. */
    private fun threadUse(dt: Long, processDelta: Long, first: Boolean): List<ThreadUse> {
        if (!threadBean.isThreadCpuTimeSupported) return emptyList()
        val ids = threadBean.allThreadIds
        val now = HashMap<Long, Long>(ids.size)
        ids.forEach { id -> threadBean.getThreadCpuTime(id).takeIf { it >= 0 }?.let { now[id] = it } }
        val previous = lastThreadTimes
        lastThreadTimes = now
        if (first || previous.isEmpty() || dt <= 0) return emptyList()
        val deltas = now.mapNotNull { (id, t) -> previous[id]?.let { id to (t - it).coerceAtLeast(0) } }
        val javaTotal = deltas.sumOf { it.second }
        val top = deltas.sortedByDescending { it.second }.take(6).filter { it.second > 0 }
        val infos = threadBean.getThreadInfo(top.map { it.first }.toLongArray())
        val named = top.mapIndexed { i, (id, t) -> ThreadUse(infos.getOrNull(i)?.threadName ?: "#$id", (t.toDouble() / dt).toFloat()) }
        val native = (processDelta - javaTotal).coerceAtLeast(0)
        return (named + ThreadUse(NATIVE, (native.toDouble() / dt).toFloat()))
            .filter { it.share >= 0.001f }.sortedByDescending { it.share }
    }

    /** Name used for CPU time outside Java threads (shown translated). */
    const val NATIVE = "native"
}
