package dev.echodesktop.core.security

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SealedFilesTest {
    @TempDir
    lateinit var dir: File

    private val secret = """{"headers":{"X-Plex-Token":"abc123"}}""".toByteArray()

    @Test
    fun `encrypted at rest and read back`() {
        val cipher = KeyFileCipher(File(dir, "data.key"))
        val file = File(dir, "queue.json")
        SealedFiles.write(file, secret, cipher)
        assertFalse("abc123" in file.readBytes().decodeToString())
        assertContentEquals(secret, SealedFiles.readOrNull(file, cipher))
    }

    @Test
    fun `plain files from older versions are still read`() {
        val file = File(dir, "queue.json").apply { writeBytes(secret) }
        assertContentEquals(secret, SealedFiles.readOrNull(file, KeyFileCipher(File(dir, "data.key"))))
        assertNull(SealedFiles.readOrNull(File(dir, "missing.json"), null))
    }

    @Test
    fun `a sealed file without its key is an error, not garbage`() {
        val file = File(dir, "queue.json")
        SealedFiles.write(file, secret, KeyFileCipher(File(dir, "a.key")))
        assertFailsWith<IOException> { SealedFiles.readOrNull(file, null) }
        assertFailsWith<Exception> { SealedFiles.readOrNull(file, KeyFileCipher(File(dir, "b.key"))) }
    }
}
