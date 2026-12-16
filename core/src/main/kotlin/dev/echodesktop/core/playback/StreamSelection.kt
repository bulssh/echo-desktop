package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Streamable

/** User preference for stream quality (setting `stream_quality`). */
enum class QualityPreference(val key: String) {
    Highest("highest"), Medium("medium"), Lowest("lowest");

    companion object {
        fun from(key: String?): QualityPreference = entries.firstOrNull { it.key == key } ?: Medium
    }
}

/** Selection rules shared by playback and downloads. */
object StreamSelection {
    fun <T> select(items: List<T>, preference: QualityPreference, quality: (T) -> Int): T? {
        if (items.isEmpty()) return null
        val sorted = items.sortedByDescending(quality)
        return when (preference) {
            QualityPreference.Highest -> sorted.first()
            QualityPreference.Lowest -> sorted.last()
            QualityPreference.Medium -> sorted[sorted.size / 2]
        }
    }

    fun server(servers: List<Streamable>, preference: QualityPreference): Streamable? =
        select(servers, preference) { it.quality }

    fun source(sources: List<Streamable.Source>, preference: QualityPreference): Streamable.Source? =
        select(sources, preference) { it.quality }
}
