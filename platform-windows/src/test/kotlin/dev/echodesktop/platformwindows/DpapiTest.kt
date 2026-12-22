package dev.echodesktop.platformwindows

import dev.echodesktop.core.security.KeyFileCipher
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

class DpapiTest {
    @Test
    fun `round trip and key file is not the raw key`(@TempDir dir: File) {
        assumeTrue(WindowsPlatform.isWindows)
        val key = ByteArray(32) { it.toByte() }
        val blob = Dpapi.protect(key)
        assertFalse(blob.contentEquals(key))
        assertContentEquals(key, Dpapi.unprotect(blob))

        val file = File(dir, "key")
        val secret = "token".toByteArray()
        val enc = KeyFileCipher(file, Dpapi).encrypt(secret)
        assertFalse(file.length() == 32L)
        assertContentEquals(secret, KeyFileCipher(file, Dpapi).decrypt(enc))
    }

    @Test
    fun `raw key from fallback is migrated`(@TempDir dir: File) {
        assumeTrue(WindowsPlatform.isWindows)
        val file = File(dir, "key")
        val enc = KeyFileCipher(file).encrypt("x".toByteArray())
        assertContentEquals("x".toByteArray(), KeyFileCipher(file, Dpapi).decrypt(enc))
        assertFalse(file.length() == 32L)
        assertContentEquals("x".toByteArray(), KeyFileCipher(file, Dpapi).decrypt(enc))
    }
}
