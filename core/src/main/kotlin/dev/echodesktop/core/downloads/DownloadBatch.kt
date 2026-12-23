package dev.echodesktop.core.downloads

/** Notices the end of a series of downloads, to say it once instead of once per track. */
class DownloadBatch {
    private val started = HashSet<String>()

    /** Number of tracks downloaded when the last one of the series has just ended, else null. */
    fun look(tasks: List<DownloadTask>): Int? {
        val active = tasks.filter { it.status == DownloadTask.Status.Queued || it.status == DownloadTask.Status.Running }
        started += active.map { it.id }
        if (active.isNotEmpty() || started.isEmpty()) return null
        val done = tasks.count { it.id in started && it.status == DownloadTask.Status.Completed }
        started.clear()
        return done.takeIf { it > 0 }
    }
}
