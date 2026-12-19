package dev.echodesktop.app.i18n

import kotlin.test.Test
import kotlin.test.assertEquals

class TrTest {
    @Test
    fun placeholdersKeepBackslashesAndDollarSigns() {
        assertEquals("""saved in C:\Users\me\Music $1""", tr("saved in {} {}", """C:\Users\me\Music""", "$1"))
    }
}
