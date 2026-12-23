package dev.echodesktop.app

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class InstalledJarsTest {
    private val time = 1_577_836_800_000L

    @Test
    fun `puts back the time of the jars and leaves the other files alone`(@TempDir folder: File) {
        val shifted = File(folder, "a.jar").apply { writeText("a"); setLastModified(time - 3_600_000) }
        val right = File(folder, "b.jar").apply { writeText("b"); setLastModified(time) }
        val other = File(folder, "app.aot").apply { writeText("c"); setLastModified(time + 10_000) }

        assertEquals(1, InstalledJars.restoreTimes(folder, time))
        assertEquals(time, shifted.lastModified())
        assertEquals(time, right.lastModified())
        assertEquals(time + 10_000, other.lastModified())
        assertEquals(0, InstalledJars.restoreTimes(folder, time))
    }
}
