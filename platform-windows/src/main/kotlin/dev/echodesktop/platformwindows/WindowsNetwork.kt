package dev.echodesktop.platformwindows

import com.sun.jna.ptr.ByteByReference
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/** Whether Windows treats the current connection as metered (phone hotspot, "Metered connection" switch). */
object WindowsNetwork {
    /** `INetworkInformationStatics`, `IConnectionProfile` and `IConnectionCost`: positions in their method tables. */
    private const val STATICS = "{5074F851-950D-4165-9C15-365619481EEA}"
    private const val INTERNET_PROFILE = 7
    private const val CONNECTION_COST = 9
    private const val COST_TYPE = 6
    private const val ROAMING = 7
    private const val OVER_LIMIT = 8

    /** `NetworkCostType`: a data plan (fixed) or paid by use (variable). */
    private val PAID = 2..3

    internal data class Cost(val type: Int, val roaming: Boolean, val overLimit: Boolean) {
        val metered: Boolean get() = type in PAID || roaming || overLimit
    }

    /** False when unknown, without a connection, and on other systems. */
    fun isMetered(): Boolean = WindowsPlatform.isWindows && runCatching { cost()?.metered }.getOrNull() == true

    /** Cost of the connection to the internet; null when there is none. */
    internal fun cost(): Cost? {
        WinRt.initialize()
        try {
            WinRt.factory("Windows.Networking.Connectivity.NetworkInformation", STATICS).use { network ->
                val profile = PointerByReference().also { network.call(INTERNET_PROFILE, it) }.value ?: return null
                return ComObject(profile).use { p ->
                    p.get(CONNECTION_COST).use { c ->
                        fun flag(slot: Int) = ByteByReference().also { c.call(slot, it) }.value.toInt() != 0
                        Cost(IntByReference().also { c.call(COST_TYPE, it) }.value, flag(ROAMING), flag(OVER_LIMIT))
                    }
                }
            }
        } finally {
            WinRt.uninitialize()
        }
    }
}
