package dev.echodesktop.app.platform

import dev.echodesktop.platformwindows.WindowsResources

typealias PowerStatus = dev.echodesktop.platformwindows.PowerStatus

/** Null when it is not known. */
fun powerStatus(): PowerStatus? = WindowsResources.powerStatus()

/** Asks the system to run Echo on its slower cores; true when it accepts. */
fun setEfficiencyMode(enabled: Boolean): Boolean = WindowsResources.setEfficiencyMode(enabled)
