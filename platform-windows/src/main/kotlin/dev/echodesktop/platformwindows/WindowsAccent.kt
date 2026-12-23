package dev.echodesktop.platformwindows

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg

/** Accent colour chosen in the Windows settings. */
object WindowsAccent {
    /** Opaque ARGB colour, or null when unknown. */
    fun read(): Int? {
        if (!WindowsPlatform.isWindows) return null
        return runCatching {
            fromAbgr(Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\DWM", "AccentColor"))
        }.getOrNull()
    }

    /** Windows stores blue and red the other way round. */
    internal fun fromAbgr(value: Int): Int =
        0xFF000000.toInt() or ((value and 0xFF) shl 16) or (value and 0xFF00) or ((value shr 16) and 0xFF)
}
