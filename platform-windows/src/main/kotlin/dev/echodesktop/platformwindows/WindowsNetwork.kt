package dev.echodesktop.platformwindows

import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.ptr.IntByReference

/** Whether Windows treats the current connection as metered (phone hotspot, "Metered connection" switch). */
object WindowsNetwork {
    private const val LIST_MANAGER = "{DCB00C01-570F-4A9B-8D69-199FDBA5723B}"
    private const val COST_MANAGER = "{DCB00008-570F-4A9B-8D69-199FDBA5723B}"
    private const val GET_COST = 3

    /** NLM_CONNECTION_COST: fixed plan, pay per use, over the limit, roaming. */
    private const val METERED = 0x2 or 0x4 or 0x10000 or 0x40000

    /** False when unknown, and on other systems. */
    fun isMetered(): Boolean = WindowsPlatform.isWindows && isMetered(runCatching { cost() }.getOrDefault(0))

    internal fun isMetered(cost: Int): Boolean = cost and METERED != 0

    internal fun cost(): Int {
        WinRt.initialize()
        try {
            val manager = WinRt.out {
                Ole32.INSTANCE.CoCreateInstance(GUID(LIST_MANAGER), null, WTypes.CLSCTX_ALL, GUID(COST_MANAGER), it).toInt()
            }
            return manager.use { m -> IntByReference().also { m.call(GET_COST, it, null) }.value }
        } finally {
            WinRt.uninitialize()
        }
    }
}
