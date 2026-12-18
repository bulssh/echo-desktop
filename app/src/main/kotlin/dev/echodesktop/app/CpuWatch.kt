package dev.echodesktop.app

import org.slf4j.Logger
import java.lang.management.ManagementFactory

/**
 * Battery watchdog: every [PERIOD_MS] it measures Echo's CPU use and, above [THRESHOLD] of one
 * core, logs the busiest threads with the top of their stack, so a hidden busy loop or a
 * screen that keeps repainting shows up in the log. Costs one thread-time snapshot per period.
 */
internal object CpuWatch {
    private const val PERIOD_MS = 30_000L
    private const val THRESHOLD = 0.08
    private const val FRAMES = 8

    fun start(log: Logger) {
        Thread({ runCatching { loop(log) }.onFailure { log.debug("CPU watch stopped", it) } }, "cpu-watch")
            .apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun loop(log: Logger) {
        val os = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean ?: return
        val threads = ManagementFactory.getThreadMXBean()
        if (!threads.isThreadCpuTimeSupported) return
        var lastCpu = os.processCpuTime
        var lastWall = System.nanoTime()
        var lastPerThread = snapshot(threads)
        while (true) {
            Thread.sleep(PERIOD_MS)
            val cpu = os.processCpuTime
            val wall = System.nanoTime()
            val perThread = snapshot(threads)
            val share = (cpu - lastCpu).toDouble() / (wall - lastWall)
            if (share > THRESHOLD) {
                val top = perThread.map { (id, t) -> id to t - (lastPerThread[id] ?: 0L) }
                    .sortedByDescending { it.second }.take(3).filter { it.second > 0 }
                val described = top.joinToString { (id, t) -> "${threads.getThreadInfo(id)?.threadName ?: id} ${t / 1_000_000} ms" }
                log.info("CPU: {}% of one core over {} s; busiest: {}; spinners shown: {}", (share * 100).toInt(),
                    (wall - lastWall) / 1_000_000_000, described, dev.echodesktop.app.ui.components.ActiveSpinners.describe().ifEmpty { "none" })
                top.firstOrNull()?.let { (id, _) ->
                    // A parked or sleeping thread's stack says nothing about where the time went.
                    threads.getThreadInfo(id, FRAMES)?.takeIf { it.threadState == Thread.State.RUNNABLE }?.stackTrace?.let { stack ->
                        log.info("CPU: busiest thread stack: {}", stack.joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" })
                    }
                }
            }
            lastCpu = cpu
            lastWall = wall
            lastPerThread = perThread
        }
    }

    private fun snapshot(threads: java.lang.management.ThreadMXBean): Map<Long, Long> =
        threads.allThreadIds.associateWith { threads.getThreadCpuTime(it) }.filterValues { it >= 0 }
}
