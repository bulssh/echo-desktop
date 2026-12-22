package dev.echodesktop.app.ui.screens

import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.downloads.DownloadTask
import dev.brahmkshatriya.echo.common.models.DownloadContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

class OfflineSizeTest {
    @TempDir
    lateinit var dir: File

    private fun task(id: String, file: File?, status: DownloadTask.Status = DownloadTask.Status.Completed, at: Long = 0) =
        DownloadTask(id, "d", DownloadContext("x", Track(id, id)), status = status, file = file?.path, createdAt = at)

    @Test
    fun `counts existing finished files once and ignores the rest`() {
        val a = File(dir, "a.flac").apply { writeBytes(ByteArray(1000)) }
        val b = File(dir, "b.mp3").apply { writeBytes(ByteArray(250)) }
        val (files, bytes) = localFiles(
            listOf(
                task("1", a, at = 1),
                task("2", b, at = 3),
                task("3", a, at = 2), // Same file downloaded twice.
                task("4", File(dir, "gone.flac")),
                task("5", b, DownloadTask.Status.Running),
                task("6", null),
            ),
        )
        assertEquals(listOf("2", "3", "1"), files.map { it.id })
        assertEquals(1250L, bytes)
    }

    @Test
    fun `nothing downloaded is zero bytes`() {
        assertEquals(emptyList<DownloadTask>() to 0L, localFiles(emptyList()))
    }
}
