package dev.echodesktop.platformwindows

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import dev.echodesktop.core.Edition
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Starts Echo hidden in the notification area when the user signs in to Windows (HKCU Run key,
 * no admin), so that opening it later only shows a window that is already loaded.
 */
object AutoStart {
    private val log = LoggerFactory.getLogger(AutoStart::class.java)
    private const val KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private val VALUE = Edition.name
    const val BACKGROUND_ARG = "--background"

    fun set(executable: File?, enabled: Boolean) {
        if (!WindowsPlatform.isWindows) return
        runCatching {
            val root = WinReg.HKEY_CURRENT_USER
            val current = runCatching { Advapi32Util.registryGetStringValue(root, KEY, VALUE) }.getOrNull()
            if (enabled && executable != null && executable.isFile) {
                val command = "\"${executable.absolutePath}\" $BACKGROUND_ARG"
                if (current != command) {
                    Advapi32Util.registrySetStringValue(root, KEY, VALUE, command)
                    log.info("Start with Windows: on")
                }
            } else if (!enabled && current != null) {
                Advapi32Util.registryDeleteValue(root, KEY, VALUE)
                log.info("Start with Windows: off")
            }
        }.onFailure { log.warn("Cannot change start with Windows", it) }
    }
}
