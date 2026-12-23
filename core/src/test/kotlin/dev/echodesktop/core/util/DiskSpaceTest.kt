package dev.echodesktop.core.util

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class DiskSpaceTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `a folder that does not exist yet has the free space of its disk`() {
        assertNotNull(DiskSpace.free(File(dir, "a/b/c.flac")))
    }

    @Test
    fun `an almost full disk is refused, an unknown one is not`() {
        DiskSpace.require(dir, needed = 10, free = DiskSpace.RESERVE_BYTES + 10)
        assertFailsWith<DiskFullException> { DiskSpace.require(dir, needed = 11, free = DiskSpace.RESERVE_BYTES + 10) }
        assertFailsWith<DiskFullException> { DiskSpace.require(dir, free = 0) }
        DiskSpace.require(dir, needed = Long.MAX_VALUE / 2, free = null)
    }
}
