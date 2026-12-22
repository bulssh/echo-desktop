package dev.echodesktop.core.security

import dev.echodesktop.core.util.AtomicFiles
import java.io.File
import java.io.IOException

/**
 * State files that may hold extension secrets (a saved queue or download list keeps tracks,
 * whose image and stream requests can carry access tokens in their headers).
 *
 * With a [SecretCipher] the content is encrypted at rest; files written before encryption
 * was enabled (plain JSON) are still read, then rewritten encrypted on the next save.
 */
object SealedFiles {
    private val MAGIC = "ECS1".toByteArray(Charsets.US_ASCII)

    @Throws(IOException::class)
    fun write(file: File, plain: ByteArray, cipher: SecretCipher?) {
        AtomicFiles.write(file, if (cipher == null) plain else MAGIC + cipher.encrypt(plain))
    }

    /** The plain content, or null if [file] does not exist. Throws if it cannot be decrypted. */
    fun readOrNull(file: File, cipher: SecretCipher?): ByteArray? {
        val bytes = AtomicFiles.readOrNull(file) ?: return null
        val sealed = bytes.size >= MAGIC.size && bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)
        if (!sealed) return bytes
        val key = cipher ?: throw IOException("${file.name} is encrypted but no key is available")
        return key.decrypt(bytes.copyOfRange(MAGIC.size, bytes.size))
    }
}
