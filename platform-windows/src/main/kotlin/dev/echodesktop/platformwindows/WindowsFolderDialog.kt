package dev.echodesktop.platformwindows

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.awt.Window
import java.io.File

/** The folder dialog of Windows (`IFileOpenDialog`): Java only has one of its own, in another style. */
object WindowsFolderDialog {
    /**
     * The chosen folder, or null when the dialog is cancelled. Waits for the answer: never to be called on the
     * interface thread, which Windows needs meanwhile for [owner].
     */
    fun pick(title: String, owner: Window?): File? = ShellCom.run {
        open().use { dialog ->
            dialog.call(SET_TITLE, WString(title))
            val answer = dialog.code(SHOW, owner?.let(Native::getWindowPointer))
            if (answer == CANCELLED) return@use null
            WinRt.check(answer, "Folder dialog")
            dialog.get(GET_RESULT).use(::pathOf)
        }
    }.getOrThrow()

    /** Ready to be shown, for folders of this computer only. */
    internal fun open(): ComObject = ShellCom.create(DIALOG_CLASS, DIALOG).also { dialog ->
        val options = IntByReference()
        dialog.call(GET_OPTIONS, options)
        dialog.call(SET_OPTIONS, options.value or PICK_FOLDERS or FILE_SYSTEM_ONLY)
    }

    internal fun optionsOf(dialog: ComObject): Int = IntByReference().also { dialog.call(GET_OPTIONS, it) }.value

    private fun pathOf(item: ComObject): File {
        val name = PointerByReference()
        item.call(GET_DISPLAY_NAME, FILE_SYSTEM_PATH, name)
        val text: Pointer = name.value
        return try { File(text.getWideString(0)) } finally { Ole32.INSTANCE.CoTaskMemFree(text) }
    }

    private const val DIALOG_CLASS = "{DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7}"
    private const val DIALOG = "{D57C7288-D4AD-4768-BE02-9D969532D960}"
    private const val SHOW = 3
    private const val SET_OPTIONS = 9
    private const val GET_OPTIONS = 10
    private const val SET_TITLE = 17
    private const val GET_RESULT = 20
    internal const val PICK_FOLDERS = 0x20
    private const val FILE_SYSTEM_ONLY = 0x40
    private const val CANCELLED = 0x800704C7.toInt()

    /** Of the item that was chosen. */
    private const val GET_DISPLAY_NAME = 5
    private const val FILE_SYSTEM_PATH = 0x80058000.toInt()
}
