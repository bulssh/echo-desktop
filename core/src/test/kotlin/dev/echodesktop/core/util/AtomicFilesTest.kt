package dev.echodesktop.core.util

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class AtomicFilesTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `write then read`() {
        val f = File(dir, "a.bin")
        AtomicFiles.write(f, byteArrayOf(1, 2, 3))
        assertContentEquals(byteArrayOf(1, 2, 3), AtomicFiles.readOrNull(f))
    }

    @Test
    fun `overwrite replaces content and leaves no temp file`() {
        val f = File(dir, "a.bin")
        AtomicFiles.write(f, "long content here".encodeToByteArray())
        AtomicFiles.write(f, "short".encodeToByteArray())
        assertEquals("short", f.readText())
        assertEquals(listOf("a.bin"), dir.list()!!.toList())
    }

    @Test
    fun `creates parent directories`() {
        val f = File(dir, "x/y/z/a.txt")
        AtomicFiles.write(f, "hi".encodeToByteArray())
        assertEquals("hi", f.readText())
    }

    @Test
    fun `missing file reads null and ignores leftover temp`() {
        val f = File(dir, "a.bin")
        assertNull(AtomicFiles.readOrNull(f))
        File(dir, ".a.bin.tmp").writeText("partial")
        assertNull(AtomicFiles.readOrNull(f))
        assertFalse(f.exists())
    }

    @Test
    fun `empty write`() {
        val f = File(dir, "e")
        AtomicFiles.write(f, ByteArray(0))
        assertEquals(0, AtomicFiles.readOrNull(f)!!.size)
    }
}
