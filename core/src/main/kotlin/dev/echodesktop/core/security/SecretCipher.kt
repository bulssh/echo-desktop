package dev.echodesktop.core.security

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Encrypts data at rest (logins, extension secrets). */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(encrypted: ByteArray): ByteArray
}

/**
 * Portable fallback: AES-256-GCM with a random key stored next to the data with
 * owner-only permissions. On Windows the DPAPI implementation is used instead, so the
 * key is bound to the Windows account and never written to disk.
 */
class KeyFileCipher(private val keyFile: File) : SecretCipher {
    private val random = SecureRandom()
    private val key: SecretKeySpec by lazy { SecretKeySpec(loadOrCreateKey(), "AES") }

    private fun loadOrCreateKey(): ByteArray {
        if (keyFile.isFile) return keyFile.readBytes().also { require(it.size == KEY_BYTES) { "invalid key file" } }
        keyFile.parentFile?.mkdirs()
        val bytes = ByteArray(KEY_BYTES).also(random::nextBytes)
        keyFile.writeBytes(bytes)
        runCatching {
            Files.setPosixFilePermissions(keyFile.toPath(), setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE))
        }
        return bytes
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return MAGIC + iv + cipher.doFinal(plain)
    }

    override fun decrypt(encrypted: ByteArray): ByteArray {
        require(encrypted.size > MAGIC.size + IV_BYTES && encrypted.copyOf(MAGIC.size).contentEquals(MAGIC)) { "not encrypted data" }
        val iv = encrypted.copyOfRange(MAGIC.size, MAGIC.size + IV_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(encrypted, MAGIC.size + IV_BYTES, encrypted.size - MAGIC.size - IV_BYTES)
    }

    private companion object {
        const val KEY_BYTES = 32
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        val MAGIC = "EDK1".toByteArray()
    }
}
