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

    @Test
    fun `disk full during a write keeps the previous content`() {
        val f = File(dir, "settings.json")
        AtomicFiles.write(f, "previous".encodeToByteArray())
        val error = kotlin.runCatching {
            AtomicFiles.write(f) { out ->
                out.write(ByteArray(1000))
                throw java.io.IOException("No space left on device")
            }
        }.exceptionOrNull()
        assertEquals("No space left on device", error?.message)
        assertEquals("previous", f.readText())
        assertEquals(listOf("settings.json"), dir.list()!!.toList()) // No temp file left behind.
    }

    @Test
    fun `an unwritable folder fails without touching anything`() {
        val blocker = File(dir, "blocked").apply { writeText("a file, not a folder") }
        val error = kotlin.runCatching { AtomicFiles.write(File(blocker, "a.json"), "x".encodeToByteArray()) }.exceptionOrNull()
        assert(error is java.io.IOException) { "got $error" }
        assertEquals("a file, not a folder", blocker.readText())
    }

    @Test
    fun `long unicode paths`() {
        // Deep folder with non-Latin names: more than 260 characters in total (Windows MAX_PATH).
        var folder = dir
        repeat(6) { folder = File(folder, "Dossier-é漢字-🎵-" + "x".repeat(40)) }
        val f = File(folder, "Ünïcødé — 音楽 🎧.json")
        // Windows paths are UTF-16; on other systems the test needs a UTF-8 file-name encoding.
        val encoding = java.nio.charset.Charset.forName(System.getProperty("sun.jnu.encoding") ?: "UTF-8")
        org.junit.jupiter.api.Assumptions.assumeTrue(encoding.newEncoder().canEncode(f.absolutePath))
        assert(f.absolutePath.length > 260)
        AtomicFiles.write(f, "ok".encodeToByteArray())
        assertEquals("ok", AtomicFiles.readOrNull(f)?.decodeToString())
    }
}
