package dev.echodesktop.platformwindows

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.WString
import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.ShlObj
import com.sun.jna.ptr.IntByReference
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Icon of Echo's own shortcuts: Start menu, desktop and pinned taskbar button (`IShellLink`).
 * The icon of the program itself is part of the installer and never changes.
 */
object WindowsShortcuts {
    private val log = LoggerFactory.getLogger(WindowsShortcuts::class.java)

    /** Gives the shortcuts to [executable] the icon file [icon], or the program's own icon when [use] is false. */
    fun setIcon(executable: File, icon: File, use: Boolean) {
        if (!WindowsPlatform.isWindows || !executable.isFile) return
        val links = folders().flatMap { shortcutsIn(it, executable.nameWithoutExtension) }
        if (links.isEmpty()) return
        ShellCom.run {
            links.forEach { link ->
                // One shortcut that cannot be changed (another account's, read-only) must not keep the others back.
                runCatching { apply(link, executable, icon, use) }
                    .onSuccess { changed -> if (changed) log.info("Icon changed: {}", link.name) }
                    .onFailure { log.warn("Cannot change the icon of {}", link.name, it) }
            }
        }.onFailure { log.warn("Cannot change the icon of the shortcuts", it) }
    }

    private fun folders(): List<File> {
        val roaming = System.getenv("APPDATA")?.let(::File)
        return listOfNotNull(
            roaming?.resolve("Microsoft/Windows/Start Menu/Programs"),
            roaming?.resolve("Microsoft/Internet Explorer/Quick Launch/User Pinned/TaskBar"),
            runCatching { File(Shell32Util.getFolderPath(ShlObj.CSIDL_DESKTOPDIRECTORY)) }.getOrNull(),
        )
    }

    /** Only the shortcuts with Echo's name are opened, not everything on the desktop. */
    internal fun shortcutsIn(folder: File, name: String): List<File> =
        folder.walkTopDown().maxDepth(2).filter { it.extension.equals("lnk", ignoreCase = true) && it.name.startsWith(name, ignoreCase = true) }.toList()

    /** Runs on a [ShellCom] thread. True when the shortcut was rewritten. */
    internal fun apply(link: File, executable: File, icon: File, use: Boolean): Boolean {
        ShellCom.create(LINK_CLASS, LINK).use { shell ->
            shell.query(PERSIST_FILE).use { file ->
                file.call(LOAD, WString(link.absolutePath), READ_WRITE)
                if (!samePath(shell.text(GET_PATH, null, 0), executable)) return false
                val ours = samePath(shell.text(GET_ICON, IntByReference()), icon)
                if (ours == use) return false
                shell.call(SET_ICON, WString((if (use) icon else executable).absolutePath), 0)
                file.call(SAVE, WString(link.absolutePath), 1)
            }
        }
        // The shell keeps the pictures of shortcuts in memory: told about this one.
        Function.getFunction("shell32", "SHChangeNotify").invoke(Void::class.java, arrayOf(ITEM_UPDATED, PATH, WString(link.absolutePath), null))
        return true
    }

    internal fun iconOf(link: File): String = ShellCom.create(LINK_CLASS, LINK).use { shell ->
        shell.query(PERSIST_FILE).use { it.call(LOAD, WString(link.absolutePath), 0) }
        shell.text(GET_ICON, IntByReference())
    }

    /** Calls a method whose first arguments are a text to fill and its size. */
    private fun ComObject.text(slot: Int, vararg rest: Any?): String {
        val memory = Memory(MAX_PATH * Native.WCHAR_SIZE.toLong()).apply { clear() }
        call(slot, memory, MAX_PATH, *rest)
        return memory.getWideString(0)
    }

    private fun samePath(path: String, file: File) = path.isNotBlank() && File(path).absolutePath.equals(file.absolutePath, ignoreCase = true)

    private const val MAX_PATH = 1024
    private const val LINK_CLASS = "{00021401-0000-0000-C000-000000000046}"
    private const val LINK = "{000214F9-0000-0000-C000-000000000046}"
    private const val PERSIST_FILE = "{0000010B-0000-0000-C000-000000000046}"
    private const val GET_PATH = 3
    private const val GET_ICON = 16
    private const val SET_ICON = 17
    private const val LOAD = 5
    private const val SAVE = 6
    private const val READ_WRITE = 2
    private const val ITEM_UPDATED = 0x2000
    private const val PATH = 5
}
