package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Chapter

/** Validation of chapters returned by extensions (untrusted input). */
object Chapters {
    private const val MAX_CHAPTERS = 500
    private const val MAX_NAME = 200

    fun sanitize(chapters: List<Chapter>): List<Chapter> = chapters
        .asSequence()
        .filter { it.startTime >= 0 && (it.endTime == null || it.endTime!! > it.startTime) }
        .map { it.copy(name = it.name.take(MAX_NAME)) }
        .distinctBy { it.startTime }
        .sortedBy { it.startTime }
        .take(MAX_CHAPTERS)
        .toList()
}
