package dev.echodesktop.platformwindows

import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/**
 * Default audio output of Windows (`IMMDeviceEnumerator`), to notice headphones that go away.
 * Opened, used and closed on one thread.
 */
class WindowsAudioOutput : AutoCloseable {
    private val devices: ComObject

    init {
        WinRt.initialize()
        devices = try {
            WinRt.out { Ole32.INSTANCE.CoCreateInstance(GUID(ENUMERATOR_CLASS), null, WTypes.CLSCTX_ALL, GUID(ENUMERATOR), it).toInt() }
        } catch (e: IllegalStateException) {
            WinRt.uninitialize()
            throw e
        }
    }

    /** Identifier of the output Windows plays on; null when there is none. */
    fun defaultId(): String? = runCatching {
        devices.get(DEFAULT_ENDPOINT, RENDER, MULTIMEDIA).use { device ->
            val text: Pointer = PointerByReference().also { device.call(DEVICE_ID, it) }.value ?: return null
            try { text.getWideString(0) } finally { Ole32.INSTANCE.CoTaskMemFree(text) }
        }
    }.getOrNull()

    /** Whether the output [id] can still play: false once unplugged, disconnected or disabled. */
    fun isActive(id: String): Boolean = runCatching {
        devices.get(DEVICE, WString(id)).use { device -> IntByReference().also { device.call(DEVICE_STATE, it) }.value == ACTIVE }
    }.getOrDefault(false)

    override fun close() {
        devices.close()
        WinRt.uninitialize()
    }

    private companion object {
        const val ENUMERATOR_CLASS = "{BCDE0395-E52F-467C-8E3D-C4579291692E}"
        const val ENUMERATOR = "{A95664D2-9614-4F35-A746-DE8DB63617E6}"
        const val DEFAULT_ENDPOINT = 4
        const val DEVICE = 5
        const val DEVICE_ID = 5
        const val DEVICE_STATE = 6
        const val RENDER = 0
        const val MULTIMEDIA = 1
        const val ACTIVE = 1
    }
}

/** Follows the default output, look after look: tells when the one in use was taken away, not when another was chosen. */
class OutputLoss(private val isActive: (String) -> Boolean) {
    private var last: String? = null

    /** True when the output of the previous look is gone. */
    fun look(current: String?): Boolean {
        val previous = last
        last = current
        return previous != null && previous != current && !isActive(previous)
    }
}
