package dev.echodesktop.telemetry

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecorderTest {
    @TempDir lateinit var dir: File

    @Test
    fun `overload drops ordinary writes, keeps critical ones and never blocks`() {
        val r = Recorder(File(dir, "a.db"), File(dir, "b.db"), flushMs = 10, capacity = 100)
        r.start()
        val gate = CountDownLatch(1)
        val busy = CountDownLatch(1)
        r.write(Target.Debug, critical = true) { busy.countDown(); gate.await() }
        assertTrue(busy.await(30, java.util.concurrent.TimeUnit.SECONDS)) // Out of the queue: it no longer takes a place in it.
        var critical = 0
        val start = System.nanoTime()
        repeat(1_000) { r.write(Target.Debug) { } }
        repeat(50) { r.write(Target.Debug, critical = true) { critical++ } }
        assertTrue(System.nanoTime() - start < 500_000_000, "the caller waited")
        gate.countDown()
        assertTrue(r.flush())
        assertEquals(50, critical)
        assertEquals(900, r.dropped.get())
        r.close()
    }

    @Test
    fun `one failing write does not lose its group`() {
        val r = Recorder(File(dir, "a.db"), File(dir, "b.db"), flushMs = 10)
        r.start()
        var after = false
        r.write(Target.Debug) { it.run("INSERT INTO nowhere VALUES(1)") }
        r.write(Target.Debug) { after = true }
        assertTrue(r.flush() && after)
        assertEquals(1, r.failed.get())
        r.close()
    }
}
