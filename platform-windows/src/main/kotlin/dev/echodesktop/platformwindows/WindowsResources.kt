package dev.echodesktop.platformwindows

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import org.slf4j.LoggerFactory

/** Power source of the computer. [batteryPercent] is null without a battery. */
data class PowerStatus(val onBattery: Boolean, val batteryPercent: Int?, val windowsSaverOn: Boolean)

/** Battery flow in milliwatts (negative while discharging) and charge in milliwatt-hours, as reported by the driver. */
data class BatteryFlow(val powerMw: Int?, val remainingMwh: Long, val fullMwh: Long, val charging: Boolean)

/** Memory of the Echo process as Windows sees it (Task Manager's "Memory" is [privateBytes]). */
data class ProcessMemory(val workingSet: Long, val peakWorkingSet: Long, val privateBytes: Long, val pageFaults: Long)

/** Bytes read and written by the process since it started (files, pipes and devices). */
data class ProcessIo(val readBytes: Long, val writeBytes: Long, val otherBytes: Long)

/**
 * Small Win32 calls used by the energy saver and the resource monitor. Every call is a cheap
 * kernel query (no allocation on the Java heap beyond one small native buffer per call) and
 * returns null on another system or when Windows refuses it, never throws.
 */
object WindowsResources {
    private val log = LoggerFactory.getLogger(WindowsResources::class.java)

    @Suppress("FunctionName")
    private interface Kernel32Ex : Library {
        fun GetCurrentProcess(): Pointer
        fun GetSystemPowerStatus(status: Pointer): Boolean
        fun SetProcessInformation(process: Pointer, infoClass: Int, info: Pointer, size: Int): Boolean
        fun K32GetProcessMemoryInfo(process: Pointer, counters: Pointer, size: Int): Boolean
        fun GetProcessIoCounters(process: Pointer, counters: Pointer): Boolean
        fun GetProcessHandleCount(process: Pointer, count: IntByReference): Boolean
        fun GetLastError(): Int
        fun OpenProcess(access: Int, inherit: Boolean, pid: Int): Pointer?
        fun SetPriorityClass(process: Pointer, priority: Int): Boolean
        fun CloseHandle(handle: Pointer): Boolean
        fun GetSystemTimes(idle: Pointer, kernel: Pointer, user: Pointer): Boolean
    }

    @Suppress("FunctionName")
    private interface PowrProf : Library {
        fun CallNtPowerInformation(level: Int, input: Pointer?, inputSize: Int, output: Pointer, outputSize: Int): Int
    }

    @Suppress("FunctionName")
    private interface User32Ex : Library {
        fun GetGuiResources(process: Pointer, flags: Int): Int
    }

    private inline fun <reified T : Library> load(name: String): T? =
        if (!WindowsPlatform.isWindows) null
        else runCatching { Native.load(name, T::class.java) }.onFailure { log.debug("{} unavailable", name, it) }.getOrNull()

    private val powrProf: PowrProf? by lazy { load<PowrProf>("powrprof") }
    private val user32: User32Ex? by lazy { load<User32Ex>("user32") }

    private val k32: Kernel32Ex? by lazy {
        if (!WindowsPlatform.isWindows) null
        else runCatching { Native.load("kernel32", Kernel32Ex::class.java) }.onFailure { log.debug("kernel32 unavailable", it) }.getOrNull()
    }

    // PROCESS_INFORMATION_CLASS.ProcessPowerThrottling and its flags (processthreadsapi.h).
    private const val PROCESS_POWER_THROTTLING = 4
    private const val THROTTLE_EXECUTION_SPEED = 0x1
    private const val PROCESS_SET_INFORMATION = 0x200
    private const val BELOW_NORMAL_PRIORITY_CLASS = 0x4000
    private const val THROTTLE_IGNORE_TIMER_RESOLUTION = 0x4

    fun powerStatus(): PowerStatus? {
        val k = k32 ?: return null
        val buf = Memory(12)
        if (!k.GetSystemPowerStatus(buf)) return null
        val ac = buf.getByte(0).toInt() and 0xFF
        val flag = buf.getByte(1).toInt() and 0xFF
        val percent = buf.getByte(2).toInt() and 0xFF
        val saver = buf.getByte(3).toInt() and 0xFF
        val hasBattery = flag != 128 && flag != 255
        return PowerStatus(
            onBattery = ac == 0,
            batteryPercent = if (hasBattery && percent in 0..100) percent else null,
            windowsSaverOn = saver == 1,
        )
    }

    /**
     * Windows "efficiency mode" (EcoQoS): the scheduler runs Echo on efficient cores at a lower
     * clock and ignores its timer-resolution requests, as Task Manager's leaf icon does.
     * [enabled] false hands the decision back to Windows. Returns true when Windows accepted it.
     */
    fun setEfficiencyMode(enabled: Boolean): Boolean {
        val k = k32 ?: return false
        fun apply(mask: Int): Boolean {
            val state = Memory(12)
            state.setInt(0, 1) // PROCESS_POWER_THROTTLING_CURRENT_VERSION
            state.setInt(4, mask) // ControlMask: the flags we decide
            state.setInt(8, if (enabled) mask else 0) // StateMask: on or off
            return k.SetProcessInformation(k.GetCurrentProcess(), PROCESS_POWER_THROTTLING, state, 12)
        }
        // The timer flag exists from Windows 11 on; Windows 10 refuses the call with it.
        val ok = apply(THROTTLE_EXECUTION_SPEED or THROTTLE_IGNORE_TIMER_RESOLUTION) || apply(THROTTLE_EXECUTION_SPEED)
        if (!ok) log.info("Efficiency mode {} refused by Windows (error {})", if (enabled) "on" else "off", k.GetLastError())
        return ok
    }

    /** Lets the other programs go first (background work in a process of ours). */
    fun lowerPriority(pid: Long): Boolean {
        val k = k32 ?: return false
        val process = k.OpenProcess(PROCESS_SET_INFORMATION, false, pid.toInt()) ?: return false
        return k.SetPriorityClass(process, BELOW_NORMAL_PRIORITY_CLASS).also { k.CloseHandle(process) }
    }

    fun memory(): ProcessMemory? {
        val k = k32 ?: return null
        // PROCESS_MEMORY_COUNTERS_EX on 64-bit Windows: 80 bytes.
        val size = 80
        val buf = Memory(size.toLong())
        buf.setInt(0, size)
        if (!k.K32GetProcessMemoryInfo(k.GetCurrentProcess(), buf, size)) return null
        return ProcessMemory(
            workingSet = buf.getLong(16),
            peakWorkingSet = buf.getLong(8),
            privateBytes = buf.getLong(72),
            pageFaults = buf.getInt(4).toLong() and 0xFFFFFFFFL,
        )
    }

    fun io(): ProcessIo? {
        val k = k32 ?: return null
        val buf = Memory(48)
        if (!k.GetProcessIoCounters(k.GetCurrentProcess(), buf)) return null
        return ProcessIo(readBytes = buf.getLong(24), writeBytes = buf.getLong(32), otherBytes = buf.getLong(40))
    }

    /** Idle, kernel (idle included) and user time of all processors, in 100 ns units. */
    fun systemTimes(): LongArray? {
        val k = k32 ?: return null
        val buf = Memory(24)
        if (!k.GetSystemTimes(buf.share(0), buf.share(8), buf.share(16))) return null
        return longArrayOf(buf.getLong(0), buf.getLong(8), buf.getLong(16))
    }

    fun handleCount(): Int? {
        val k = k32 ?: return null
        val count = IntByReference()
        return if (k.GetProcessHandleCount(k.GetCurrentProcess(), count)) count.value else null
    }

    /** SYSTEM_BATTERY_STATE; null without a battery. The rate is unknown on some drivers. */
    fun battery(): BatteryFlow? {
        val p = powrProf ?: return null
        val buf = Memory(BATTERY_STATE_SIZE.toLong())
        if (p.CallNtPowerInformation(SYSTEM_BATTERY_STATE, null, 0, buf, BATTERY_STATE_SIZE) != 0 || buf.getByte(1).toInt() == 0) return null
        val rate = buf.getInt(16)
        return BatteryFlow(
            powerMw = rate.takeIf { it != Int.MIN_VALUE && it != 0 },
            remainingMwh = buf.getInt(12).toLong() and 0xFFFFFFFFL,
            fullMwh = buf.getInt(8).toLong() and 0xFFFFFFFFL,
            charging = buf.getByte(2).toInt() != 0,
        )
    }

    /** GDI and USER objects held by the process (a leak of either ends in drawing failures). */
    fun guiObjects(): Pair<Int, Int>? {
        val u = user32 ?: return null
        val process = k32?.GetCurrentProcess() ?: return null
        return u.GetGuiResources(process, 0) to u.GetGuiResources(process, 1)
    }

    private const val SYSTEM_BATTERY_STATE = 5
    private const val BATTERY_STATE_SIZE = 32
}
