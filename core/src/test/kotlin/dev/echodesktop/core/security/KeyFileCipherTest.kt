package dev.echodesktop.core.security

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KeyFileCipherTest {
    @TempDir
    lateinit var dir: File

    private fun cipher() = KeyFileCipher(File(dir, "sub/key.bin"))

    @Test
    fun `roundtrip`() {
        val c = cipher()
        val plain = "héllo wörld \u0000 data".encodeToByteArray()
        assertContentEquals(plain, c.decrypt(c.encrypt(plain)))
        assertContentEquals(ByteArray(0), c.decrypt(c.encrypt(ByteArray(0))))
    }

    @Test
    fun `two encryptions differ`() {
        val c = cipher()
        val plain = "same".encodeToByteArray()
        assertFalse(c.encrypt(plain).contentEquals(c.encrypt(plain)))
    }

    @Test
    fun `ciphertext does not contain plaintext`() {
        val enc = cipher().encrypt("PLAINTEXT-MARKER".encodeToByteArray())
        assertFalse("PLAINTEXT-MARKER" in enc.decodeToString())
    }

    @Test
    fun `tampered ciphertext fails`() {
        val c = cipher()
        val enc = c.encrypt("secret".encodeToByteArray())
        for (i in listOf(enc.size - 1, enc.size / 2, 6)) {
            val bad = enc.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertFailsWith<Exception> { c.decrypt(bad) }
        }
    }

    @Test
    fun `key persists across instances`() {
        val enc = cipher().encrypt("persist".encodeToByteArray())
        assertTrue(File(dir, "sub/key.bin").isFile)
        assertEquals("persist", cipher().decrypt(enc).decodeToString())
    }

    @Test
    fun `different key cannot decrypt`() {
        val enc = cipher().encrypt("x".encodeToByteArray())
        val other = KeyFileCipher(File(dir, "other.key"))
        assertFailsWith<Exception> { other.decrypt(enc) }
    }

    @Test
    fun `garbage fails`() {
        val c = cipher()
        assertFailsWith<Exception> { c.decrypt(ByteArray(0)) }
        assertFailsWith<Exception> { c.decrypt("garbage".encodeToByteArray()) }
        assertFailsWith<Exception> { c.decrypt(ByteArray(100) { it.toByte() }) }
        assertFailsWith<Exception> { c.decrypt("EDK1".encodeToByteArray() + ByteArray(40)) }
    }

    @Test
    fun `invalid key file is rejected`() {
        val f = File(dir, "bad.key").also { it.writeBytes(ByteArray(5)) }
        assertFailsWith<IllegalArgumentException> { KeyFileCipher(f).encrypt(ByteArray(1)) }
    }
}
