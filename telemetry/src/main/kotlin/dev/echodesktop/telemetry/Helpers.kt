package dev.echodesktop.telemetry

import dev.echodesktop.core.telemetry.TelemetryEvent
import java.util.Timer
import java.util.TimerTask

/** The last events in memory, attached to errors and snapshots. */
internal class Breadcrumbs(private val capacity: Int = 100) {
    private val events = ArrayDeque<TelemetryEvent>()

    @Synchronized
    fun add(event: TelemetryEvent) {
        if (events.size == capacity) events.removeFirst()
        events.addLast(event)
    }

    fun last(count: Int): List<String> = synchronized(this) { events.takeLast(count) }.map { e ->
        val detail = DETAILS.firstNotNullOfOrNull { k -> e.props[k]?.let { "$k=$it" } } ?: e.message
        listOfNotNull(Times.local(e.atMs).substring(11, 23), e.name, detail?.take(120)).joinToString(" ")
    }

    private companion object {
        val DETAILS = listOf("command", "target", "shortcut", "screen", "setting", "to", "operation", "query", "status", "title", "reason")
    }
}

/**
 * Groups the changes of one setting that follow each other (a dragged slider) into a single
 * event with the first old value, the last new value and the number of changes.
 */
internal class Coalescer(private val quietMs: Long = 700, private val emit: (TelemetryEvent) -> Unit) {
    private class Pending(val first: TelemetryEvent, var task: TimerTask?)

    private val pending = HashMap<String, Pending>()
    private val timer by lazy { Timer("telemetry-settings", true) }

    /** False for an event that went through already and must now be written. */
    @Synchronized
    fun offer(event: TelemetryEvent): Boolean {
        if ("changes" in event.props) return false
        val key = "${event.props["scope"]}/${event.props["setting"]}"
        val open = pending.getOrPut(key) { Pending(event, null) }
        open.first["new"] = event.props["new"]
        count[key] = (count[key] ?: 0) + 1
        open.task?.cancel()
        open.task = object : TimerTask() { override fun run() = flush(key) }.also { timer.schedule(it, quietMs) }
        return true
    }

    private val count = HashMap<String, Int>()

    private fun flush(key: String) {
        val done = synchronized(this) {
            val p = pending.remove(key) ?: return
            p.first["changes"] = count.remove(key)
            p.first
        }
        // A slider put back where it was is still worth knowing: "changes" says it moved.
        emit(done)
    }

    fun flushAll() = synchronized(this) { pending.keys.toList() }.forEach(::flush)
}

/** Time spent in each window state. */
internal class WindowTimes {
    private val totals = HashMap<String, Long>()
    private var state = "starting"
    private var since = System.nanoTime()

    @Synchronized
    fun enter(next: String) {
        snapshot()
        state = next
    }

    @Synchronized
    fun snapshot(): Map<String, Long> {
        val now = System.nanoTime()
        totals.merge(state, (now - since) / 1_000_000, Long::plus)
        since = now
        return totals.toMap()
    }
}

/** Asks the UI thread to run something once a second and notes how long it takes; a long wait is a freeze. */
internal class UiWatch(
    private val ui: Thread,
    private val post: (Runnable) -> Unit,
    private val active: () -> Boolean,
    private val isClosed: () -> Boolean,
    private val onFreeze: (Long, List<String>) -> Unit,
) : Thread("telemetry-ui-watch") {
    @Volatile var lastLatencyMs: Double? = null
        private set

    init { isDaemon = true }

    override fun run() {
        try {
            while (!isClosed()) {
                sleep(PERIOD_MS)
                if (!active()) {
                    lastLatencyMs = null
                    continue
                }
                val start = System.nanoTime()
                val done = java.util.concurrent.CountDownLatch(1)
                post { done.countDown() }
                var stack: List<String>? = null
                while (!done.await(FREEZE_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    // The stack at the first late answer shows what holds the interface.
                    if (stack == null) stack = ui.stackTrace.take(STACK_DEPTH).map { it.toString() }
                    if (isClosed()) return
                }
                val ms = (System.nanoTime() - start) / 1e6
                lastLatencyMs = ms
                stack?.let { onFreeze(ms.toLong(), it) }
            }
        } catch (_: InterruptedException) {
            currentThread().interrupt()
        }
    }

    private companion object {
        const val PERIOD_MS = 1_000L
        const val FREEZE_MS = 400L
        const val STACK_DEPTH = 40
    }
}
