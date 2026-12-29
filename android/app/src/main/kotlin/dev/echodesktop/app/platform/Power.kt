package dev.echodesktop.app.platform

import android.os.BatteryManager
import android.os.PowerManager
import dev.echodesktop.app.EchoApplication

/** Power source of the phone. [windowsSaverOn] keeps the name it has on the desktop: the energy saver of the system. */
data class PowerStatus(val onBattery: Boolean, val batteryPercent: Int?, val windowsSaverOn: Boolean)

/** Being on battery is the normal life of a phone: only its energy saver counts. */
fun powerStatus(): PowerStatus? {
    val app = EchoApplication.instance
    val battery = app.getSystemService(BatteryManager::class.java) ?: return null
    return PowerStatus(
        onBattery = false,
        batteryPercent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 },
        windowsSaverOn = app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true,
    )
}

/** Android puts what is not on screen on its slower cores by itself. */
@Suppress("UNUSED_PARAMETER")
fun setEfficiencyMode(enabled: Boolean): Boolean = false
