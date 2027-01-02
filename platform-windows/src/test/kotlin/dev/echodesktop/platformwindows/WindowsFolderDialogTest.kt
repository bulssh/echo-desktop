package dev.echodesktop.platformwindows

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import kotlin.test.assertEquals

class WindowsFolderDialogTest {
    /** Showing it would wait for somebody. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `the dialog of Windows is there and asks for folders`() {
        val options = ShellCom.run { WindowsFolderDialog.open().use(WindowsFolderDialog::optionsOf) }.getOrThrow()
        assertEquals(WindowsFolderDialog.PICK_FOLDERS, options and WindowsFolderDialog.PICK_FOLDERS)
    }
}
