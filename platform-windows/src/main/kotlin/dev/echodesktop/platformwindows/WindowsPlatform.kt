package dev.echodesktop.platformwindows

import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.ShlObj
import java.io.File

object WindowsPlatform {
    val isWindows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    /** The pictures of the user, asked to Windows: this folder is often moved to an online drive. */
    fun pictures() = File(Shell32Util.getFolderPath(ShlObj.CSIDL_MYPICTURES))
}
