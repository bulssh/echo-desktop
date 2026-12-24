package dev.echodesktop.platformwindows

import com.sun.jna.Memory
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.ptr.IntByReference
import org.slf4j.LoggerFactory
import java.io.File

/** Shortcuts shown by a right click on the taskbar button (`ICustomDestinationList`). */
object WindowsJumpList {
    data class Entry(val title: String, val argument: String)

    private val log = LoggerFactory.getLogger(WindowsJumpList::class.java)

    /** Replaces the shortcuts. Each one starts [executable] with its argument. */
    fun set(executable: File, entries: List<Entry>) {
        if (!WindowsPlatform.isWindows || !executable.isFile) return
        ShellCom.run { write(executable, entries) }.onFailure { log.warn("Cannot fill the jump list", it) }
    }

    /** Runs on a [ShellCom] thread. [appId]: only for a process Windows does not take for an application of its own. */
    internal fun write(executable: File, entries: List<Entry>, appId: String? = null) {
        ShellCom.create(DESTINATION_LIST_CLASS, DESTINATION_LIST).use { list ->
            if (appId != null) list.call(SET_APP_ID, WString(appId))
            list.get(BEGIN_LIST, IntByReference(), GUID(OBJECT_ARRAY)).close()
            if (entries.isNotEmpty()) ShellCom.create(COLLECTION_CLASS, COLLECTION).use { links ->
                entries.forEach { entry -> link(executable, entry).use { links.call(ADD_OBJECT, it.pointer) } }
                links.query(OBJECT_ARRAY).use { list.call(ADD_USER_TASKS, it.pointer) }
            }
            list.call(COMMIT_LIST)
        }
    }

    private fun link(executable: File, entry: Entry): ComObject = ShellCom.create(LINK_CLASS, LINK).also { link ->
        link.call(SET_PATH, WString(executable.absolutePath))
        link.call(SET_ARGUMENTS, WString("\"${entry.argument}\""))
        link.call(SET_ICON, WString(executable.absolutePath), 0)
        link.query(PROPERTY_STORE).use { store ->
            val title = Memory((entry.title.length + 1) * 2L).apply { setWideString(0, entry.title) }
            val key = Memory(20).apply {
                write(0, GUID(TITLE_KEY).also { it.write() }.pointer.getByteArray(0, 16), 0, 16)
                setInt(16, TITLE_ID)
            }
            val value = Memory(24).apply { clear(); setShort(0, WIDE_STRING); setPointer(8, title) }
            store.call(SET_VALUE, key, value)
            store.call(COMMIT_STORE)
        }
    }

    private const val DESTINATION_LIST_CLASS = "{77F10CF0-3DB5-4966-B520-B7C54FD35ED6}"
    private const val DESTINATION_LIST = "{6332DEBF-87B5-4670-90C0-5E57B408A49E}"
    private const val COLLECTION_CLASS = "{2D3468C1-36A7-43B6-AC24-D3F02FD9607A}"
    private const val COLLECTION = "{5632B1A4-E38A-400A-928A-D4CD63230295}"
    private const val OBJECT_ARRAY = "{92CA9DCD-5622-4BBA-A805-5E9F541BD8C9}"
    private const val LINK_CLASS = "{00021401-0000-0000-C000-000000000046}"
    private const val LINK = "{000214F9-0000-0000-C000-000000000046}"
    private const val PROPERTY_STORE = "{886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99}"
    private const val TITLE_KEY = "{F29F85E0-4FF9-1068-AB91-08002B27B3D9}"
    private const val TITLE_ID = 2
    private const val WIDE_STRING: Short = 31
    private const val SET_APP_ID = 3
    private const val BEGIN_LIST = 4
    private const val ADD_USER_TASKS = 7
    private const val COMMIT_LIST = 8
    private const val ADD_OBJECT = 5
    private const val SET_ARGUMENTS = 11
    private const val SET_ICON = 17
    private const val SET_PATH = 20
    private const val SET_VALUE = 6
    private const val COMMIT_STORE = 7
}
