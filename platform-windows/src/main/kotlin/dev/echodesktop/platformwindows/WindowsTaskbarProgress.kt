package dev.echodesktop.platformwindows

import com.sun.jna.Native
import java.awt.Window

/** The green bar over the taskbar icon of a window (`ITaskbarList3`). */
object WindowsTaskbarProgress {
    /** Shows [fraction] (0 to 1), or removes the bar when null. Fails while the window has no taskbar button. */
    fun show(window: Window, fraction: Float?): Result<Unit> = runCatching {
        val handle = checkNotNull(Native.getWindowPointer(window)) { "No window handle" }
        ShellCom.run {
            ShellCom.create(WindowsThumbButtons.TASKBAR_CLASS, WindowsThumbButtons.TASKBAR).use { taskbar ->
                taskbar.call(WindowsThumbButtons.INITIALIZE)
                // The value alone turns the bar on; a value of 0 would show nothing at all.
                if (fraction == null) taskbar.call(SET_STATE, handle, NO_PROGRESS)
                else taskbar.call(SET_VALUE, handle, (fraction * STEPS).toLong().coerceIn(1, STEPS), STEPS)
            }
        }.getOrThrow()
    }

    private const val SET_VALUE = 9
    private const val SET_STATE = 10
    private const val NO_PROGRESS = 0
    private const val STEPS = 100L
}
