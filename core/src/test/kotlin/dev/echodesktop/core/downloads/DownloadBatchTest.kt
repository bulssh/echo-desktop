package dev.echodesktop.core.downloads

import dev.brahmkshatriya.echo.common.models.DownloadContext
import dev.brahmkshatriya.echo.common.models.Progress
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.downloads.DownloadTask.Status
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadBatchTest {
    private fun tasks(vararg states: Status) = states.mapIndexed { i, s -> DownloadTask("$i", "dl", DownloadContext("music", Track("$i", "t")), s) }

    @Test
    fun `the end of a series is told once, with the tracks of that series only`() {
        val batch = DownloadBatch()
        assertNull(batch.look(tasks(Status.Completed)), "downloads of an earlier session")
        assertNull(batch.look(tasks(Status.Completed, Status.Running, Status.Queued, Status.Queued)))
        assertNull(batch.look(tasks(Status.Completed, Status.Completed, Status.Failed, Status.Running)))
        val end = tasks(Status.Completed, Status.Completed, Status.Failed, Status.Completed)
        assertEquals(2, batch.look(end))
        assertNull(batch.look(end))
    }

    @Test
    fun `progress counts the series under way, finished tracks included`() {
        val batch = DownloadBatch()
        fun see(tasks: List<DownloadTask>) = batch.look(tasks).let { batch.progress(tasks) }
        assertNull(see(tasks(Status.Completed)))
        assertEquals(0f, see(tasks(Status.Completed, Status.Running, Status.Queued)))
        val half = tasks(Status.Completed, Status.Completed, Status.Running)
        assertEquals(0.75f, see(half.map { if (it.id == "2") it.copy(progress = Progress(size = 100, progress = 50)) else it }))
        assertNull(see(tasks(Status.Completed, Status.Completed, Status.Completed)))
    }

    @Test
    fun `nothing is told when every download failed or was cancelled`() {
        val batch = DownloadBatch()
        batch.look(tasks(Status.Running, Status.Queued))
        assertNull(batch.look(tasks(Status.Failed, Status.Cancelled)))
    }
}
