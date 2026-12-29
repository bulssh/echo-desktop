package dev.echodesktop.app

import android.os.Process
import android.os.SystemClock

internal object StartupTimer {
    fun sinceLaunch(): Long = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
}
