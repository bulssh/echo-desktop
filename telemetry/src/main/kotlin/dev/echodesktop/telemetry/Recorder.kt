package dev.echodesktop.telemetry

import org.slf4j.LoggerFactory
import java.io.File
import java.lang.management.ManagementFactory
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.SQLException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Which database a write goes to. */
internal enum class Target { Debug, Listening }

/** Executes statements for one write; prepared statements are kept between writes. */
internal class Db(val connection: Connection) : AutoCloseable {
    private val prepared = HashMap<String, PreparedStatement>()

    fun run(sql: String, vararg values: Any?): Int = runAll(sql, values.asList())

    fun runAll(sql: String, values: List<Any?>): Int = prepared.getOrPut(sql) { connection.prepareStatement(sql) }.bind(values).executeUpdate()

    override fun close() {
        prepared.values.forEach { runCatching { it.close() } }
        connection.close()
    }
}

/**
 * Bounded queue and its single writer thread. Callers only append to memory. Writes are grouped
 * in one transaction every [flushMs], or at once for a critical one. When the queue is full,
 * ordinary writes are dropped and counted; the caller never waits.
 */
internal class Recorder(
    private val debugFile: File,
    private val listeningFile: File,
    private val flushMs: Long = 2_000,
    private val capacity: Int = 8_000,
    private val onOpened: (Db, Db) -> Unit = { _, _ -> },
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(Recorder::class.java)

    private class Write(val target: Target, val run: (Db) -> Unit)

    private val lock = ReentrantLock()
    private val wake = lock.newCondition()
    private val idle = lock.newCondition()
    private var queue = ArrayList<Write>()
    private var urgent = false
    private var closing = false
    /** True from the start: the databases are being opened. */
    private var writing = true

    val produced = AtomicLong()
    val written = AtomicLong()
    val dropped = AtomicLong()
    val failed = AtomicLong()

    @Volatile var lastWriteMs = 0.0
        private set
    @Volatile var maxWriteMs = 0.0
        private set
    val queued: Int get() = lock.withLock { queue.size }

    private val thread = Thread(::loop, THREAD_NAME).apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 2 }

    private val started = java.util.concurrent.atomic.AtomicBoolean()
    val isStarted: Boolean get() = started.get()

    /** Opens the databases, once. */
    fun start() {
        if (started.compareAndSet(false, true)) thread.start()
    }

    fun write(target: Target, critical: Boolean = false, run: (Db) -> Unit) {
        produced.incrementAndGet()
        lock.withLock {
            val limit = if (critical || target == Target.Listening) capacity * 2 else capacity
            if (closing || queue.size >= limit) {
                dropped.incrementAndGet()
                return
            }
            queue += Write(target, run)
            if (critical) urgent = true
            // The writer sleeps while the queue is empty, then waits for the group to fill.
            if (queue.size == 1 || urgent || queue.size == GROUP) wake.signal()
        }
    }

    /** Waits until everything queued so far is on disk (exports, tests, end of the session). */
    fun flush(timeoutMs: Long = 5_000): Boolean = lock.withLock {
        urgent = true
        wake.signal()
        var left = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (queue.isNotEmpty() || writing) {
            if (left <= 0 || !thread.isAlive) return false
            left = idle.awaitNanos(left)
        }
        true
    }

    private fun take(): List<Write>? = lock.withLock {
        writing = false
        idle.signalAll()
        while (queue.isEmpty() && !closing) wake.await()
        if (queue.isEmpty()) return null
        var left = TimeUnit.MILLISECONDS.toNanos(flushMs)
        while (!urgent && !closing && queue.size < GROUP && left > 0) left = wake.awaitNanos(left)
        urgent = false
        writing = true
        queue.also { queue = ArrayList() }
    }

    private fun loop() {
        var debug: Db? = null
        var listening: Db? = null
        try {
            debug = open(debugFile, DebugSchema.migrations, DebugSchema.views)
            listening = open(listeningFile, ListeningSchema.migrations, ListeningSchema.views)
            onOpened(debug, listening)
            while (true) {
                val batch = take() ?: break
                val start = System.nanoTime()
                commit(debug, batch.filter { it.target == Target.Debug })
                commit(listening, batch.filter { it.target == Target.Listening })
                lastWriteMs = (System.nanoTime() - start) / 1e6
                if (lastWriteMs > maxWriteMs) maxWriteMs = lastWriteMs
            }
        } catch (e: Exception) {
            // The recorder is an instrument: when it fails, the music goes on without it.
            log.warn("Telemetry recorder stopped", e)
        } finally {
            lock.withLock {
                closing = true
                writing = false
                dropped.addAndGet(queue.size.toLong())
                queue.clear()
                idle.signalAll()
            }
            runCatching { debug?.close() }
            runCatching { listening?.close() }
        }
    }

    private fun commit(db: Db, batch: List<Write>) {
        if (batch.isEmpty()) return
        try {
            db.connection.autoCommit = false
            var ok = 0L
            batch.forEach { w ->
                try {
                    w.run(db)
                    ok++
                } catch (e: SQLException) {
                    // One bad row must not lose its group.
                    if (failed.getAndIncrement() == 0L) log.warn("Telemetry write failed", e)
                }
            }
            db.connection.commit()
            written.addAndGet(ok)
        } catch (e: SQLException) {
            if (failed.getAndAdd(batch.size.toLong()) == 0L) log.warn("Telemetry group lost (disk full?)", e)
            runCatching { db.connection.rollback() }
        } finally {
            runCatching { db.connection.autoCommit = true }
        }
    }

    /** CPU time of the writer thread since the start, in nanoseconds. */
    fun cpuNanos(): Long = runCatching { ManagementFactory.getThreadMXBean().getThreadCpuTime(thread.threadId()) }.getOrDefault(0L).coerceAtLeast(0)

    override fun close() {
        lock.withLock {
            closing = true
            wake.signal()
        }
        if (Thread.currentThread() !== thread) thread.join(CLOSE_TIMEOUT_MS)
    }

    companion object {
        const val THREAD_NAME = "telemetry-writer"
        private const val GROUP = 500
        private const val CLOSE_TIMEOUT_MS = 3_000L
        private val log = LoggerFactory.getLogger(Recorder::class.java)

        /** Opens or creates a database. An unreadable file is moved aside, never deleted. */
        fun open(file: File, migrations: List<String>, views: Map<String, Pair<String, String>>): Db {
            file.absoluteFile.parentFile.mkdirs()
            return try {
                prepare(file, migrations, views)
            } catch (e: SQLException) {
                if (!file.exists()) throw e
                val aside = File(file.parentFile, "${file.nameWithoutExtension}-corrupt-${System.currentTimeMillis()}.db")
                log.warn("{} is unreadable, kept as {}", file.name, aside.name, e)
                listOf("", "-wal", "-shm").forEach { File(file.path + it).renameTo(File(aside.path + it)) }
                prepare(file, migrations, views)
            }
        }

        private fun prepare(file: File, migrations: List<String>, views: Map<String, Pair<String, String>>): Db {
            val connection = Sql.open(file)
            try {
                Sql.migrate(connection, migrations)
                connection.createStatement().use { s ->
                    val signature = views.toString().hashCode()
                    val current = s.executeQuery("PRAGMA application_id").use { it.next(); it.getInt(1) }
                    if (current != signature) {
                        views.forEach { (name, view) ->
                            s.execute("DROP VIEW IF EXISTS $name")
                            s.execute("CREATE VIEW $name AS ${view.second.trimIndent()}")
                        }
                        s.execute("PRAGMA application_id=$signature")
                    }
                }
            } catch (e: SQLException) {
                connection.close()
                throw e
            }
            return Db(connection)
        }
    }
}
