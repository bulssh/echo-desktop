package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Streamable

/**
 * User preference for stream quality (setting `stream_quality`).
 *
 * The fixed choices cap the bitrate in kbps ([capKbps]): the best stream at or below the cap
 * is chosen, or the lowest one when every stream is above it. [Highest] takes the best stream
 * (lossless when offered). [Medium] and [Lowest] are the earlier relative choices, still read
 * from old settings.
 */
enum class QualityPreference(val key: String, val capKbps: Int? = null) {
    Highest("highest"),
    Kbps320("320", 320),
    Kbps256("256", 256),
    Kbps192("192", 192),
    Kbps128("128", 128),
    Kbps96("96", 96),
    Medium("medium"),
    Lowest("lowest");

    companion object {
        /** Choices offered in the settings, best first. */
        val choices = listOf(Highest, Kbps320, Kbps256, Kbps192, Kbps128, Kbps96, Lowest)

        fun from(key: String?): QualityPreference = entries.firstOrNull { it.key == key } ?: Highest
    }
}

/** Selection rules shared by playback and downloads. */
object StreamSelection {
    fun <T> select(items: List<T>, preference: QualityPreference, quality: (T) -> Int): T? {
        if (items.isEmpty()) return null
        val sorted = items.sortedByDescending(quality)
        val cap = preference.capKbps
        return when {
            cap != null -> sorted.firstOrNull { quality(it) in 1..cap } ?: sorted.last()
            preference == QualityPreference.Lowest -> sorted.last()
            preference == QualityPreference.Medium -> sorted[sorted.size / 2]
            else -> sorted.first()
        }
    }

    fun server(servers: List<Streamable>, preference: QualityPreference): Streamable? =
        select(servers, preference) { it.quality }

    fun source(sources: List<Streamable.Source>, preference: QualityPreference): Streamable.Source? =
        select(sources, preference) { it.quality }
}
