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

    /** How far the series [look] has just seen is, from 0 to 1; null when none is under way. */
    fun progress(tasks: List<DownloadTask>): Float? {
        val series = tasks.filter { it.id in started }.ifEmpty { return null }
        return series.sumOf { task ->
            when (task.status) {
                DownloadTask.Status.Queued -> 0.0
                DownloadTask.Status.Running, DownloadTask.Status.Paused ->
                    task.progress.run { if (size > 0) (progress.toDouble() / size).coerceIn(0.0, 1.0) else 0.0 }
                else -> 1.0
            }
        }.div(series.size).toFloat()
    }
}
