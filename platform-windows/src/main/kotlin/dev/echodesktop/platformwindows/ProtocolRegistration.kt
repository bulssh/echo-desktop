package dev.echodesktop.platformwindows

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Registers the `echotube://` link protocol for the current user only (HKCU, no admin).
 * Done at start-up by the installed application so the command always points to the
 * current executable. Removed by [unregister]; see docs for uninstall leftovers.
 */
object ProtocolRegistration {
    private val log = LoggerFactory.getLogger(ProtocolRegistration::class.java)
    private const val KEY = "Software\\Classes\\echotube"

    fun register(executable: File) {
        if (!WindowsPlatform.isWindows || !executable.isFile) return
        runCatching {
            val command = "\"${executable.absolutePath}\" \"%1\""
            val root = WinReg.HKEY_CURRENT_USER
            val current = runCatching { Advapi32Util.registryGetStringValue(root, "$KEY\\shell\\open\\command", "") }.getOrNull()
            if (current == command) return
            Advapi32Util.registryCreateKey(root, "$KEY\\shell\\open\\command")
            Advapi32Util.registrySetStringValue(root, KEY, "", "URL:Echo Tube")
            Advapi32Util.registrySetStringValue(root, KEY, "URL Protocol", "")
            Advapi32Util.registryCreateKey(root, "$KEY\\DefaultIcon")
            Advapi32Util.registrySetStringValue(root, "$KEY\\DefaultIcon", "", "\"${executable.absolutePath}\",0")
            Advapi32Util.registrySetStringValue(root, "$KEY\\shell\\open\\command", "", command)
            log.info("Registered the echotube:// protocol")
        }.onFailure { log.warn("Cannot register the echotube:// protocol", it) }
    }

    fun unregister() {
        if (!WindowsPlatform.isWindows) return
        runCatching {
            if (Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, KEY)) {
                Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, "$KEY\\shell\\open\\command")
                Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, "$KEY\\shell\\open")
                Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, "$KEY\\shell")
                Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, "$KEY\\DefaultIcon")
                Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, KEY)
            }
        }.onFailure { log.warn("Cannot unregister the echotube:// protocol", it) }
    }

    /** Path of the installed launcher (set by jpackage), or null when run from Gradle. */
    fun launcher(): File? = System.getProperty("jpackage.app-path")?.let(::File)
}
