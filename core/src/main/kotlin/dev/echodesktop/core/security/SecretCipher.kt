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

/** Protects the data key at rest, e.g. with Windows DPAPI (bound to the user account). */
interface KeyProtector {
    fun protect(key: ByteArray): ByteArray
    fun unprotect(blob: ByteArray): ByteArray

    /** No OS protection: the key file relies on file permissions only. */
    object None : KeyProtector {
        override fun protect(key: ByteArray) = key
        override fun unprotect(blob: ByteArray) = blob
    }
}

/**
 * AES-256-GCM with a random data key stored in [keyFile]. The key file is wrapped by
 * [protector]; on Windows this is DPAPI, so copying the file to another account or
 * computer does not reveal the key. Elsewhere the file gets owner-only permissions.
 */
class KeyFileCipher(private val keyFile: File, private val protector: KeyProtector = KeyProtector.None) : SecretCipher {
    private val random = SecureRandom()
    private val key: SecretKeySpec by lazy { SecretKeySpec(loadOrCreateKey(), "AES") }

    private fun loadOrCreateKey(): ByteArray {
        if (keyFile.isFile) {
            val stored = keyFile.readBytes()
            // A raw key written before OS protection was available is wrapped on first use.
            if (stored.size == KEY_BYTES && protector != KeyProtector.None) {
                writeKey(protector.protect(stored))
                return stored
            }
            return protector.unprotect(stored).also { require(it.size == KEY_BYTES) { "invalid key file" } }
        }
        keyFile.parentFile?.mkdirs()
        val bytes = ByteArray(KEY_BYTES).also(random::nextBytes)
        writeKey(protector.protect(bytes))
        return bytes
    }

    private fun writeKey(content: ByteArray) {
        dev.echodesktop.core.util.AtomicFiles.write(keyFile, content)
        runCatching {
            Files.setPosixFilePermissions(keyFile.toPath(), setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE))
        }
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
