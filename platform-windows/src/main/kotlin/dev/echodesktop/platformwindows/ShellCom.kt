package dev.echodesktop.platformwindows

import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WTypes
import kotlin.concurrent.thread

/** Windows shell objects (taskbar, shortcuts). They want a thread of their own kind, kept only for the call. */
internal object ShellCom {
    private const val APARTMENT_THREADED = 2

    /** Runs [block] on a short-lived thread set up for the shell, and hands back how it went. */
    fun <T> run(block: () -> T): Result<T> {
        var result: Result<T>? = null
        thread(name = "windows-shell", isDaemon = true) {
            result = runCatching {
                WinRt.check(Ole32.INSTANCE.CoInitializeEx(null, APARTMENT_THREADED).toInt(), "CoInitializeEx")
                try { block() } finally { Ole32.INSTANCE.CoUninitialize() }
            }
        }.join()
        return checkNotNull(result)
    }

    fun create(classId: String, iid: String): ComObject =
        WinRt.out { Ole32.INSTANCE.CoCreateInstance(GUID(classId), null, WTypes.CLSCTX_INPROC_SERVER, GUID(iid), it).toInt() }
}
