package dev.echodesktop.platformwindows

import com.sun.jna.platform.win32.Crypt32Util
import dev.echodesktop.core.security.KeyProtector

/** Windows Data Protection API: data can only be decrypted by the same Windows user. */
object Dpapi : KeyProtector {
    private val entropy = "EchoDesktop/key/v1".toByteArray()

    val isAvailable: Boolean get() = WindowsPlatform.isWindows

    override fun protect(key: ByteArray): ByteArray = Crypt32Util.cryptProtectData(key, entropy, 0, "Echo Desktop", null)

    override fun unprotect(blob: ByteArray): ByteArray = Crypt32Util.cryptUnprotectData(blob, entropy, 0, null)
}
