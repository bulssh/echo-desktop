package dev.echodesktop.app.ui.components

import dev.brahmkshatriya.echo.common.models.Track

/** Sort orders offered above track lists (same list as the Android app). */
enum class TrackSort(val label: String) {
    Original("Original order"),
    Title("Title"),
    Artist("Artist"),
    Album("Album"),
    Duration("Duration"),
    ReleaseDate("Release date"),
    DateAdded("Date added"),
    ;

    fun apply(tracks: List<Track>, reversed: Boolean): List<Track> {
        val sorted = when (this) {
            Original -> tracks
            Title -> tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            Artist -> tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.artists.firstOrNull()?.name ?: "" })
            Album -> tracks.sortedWith(compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.album?.title ?: "" }
                .thenBy { it.albumDiscNumber ?: 0 }.thenBy { it.albumOrderNumber ?: 0 })
            Duration -> tracks.sortedBy { it.duration ?: 0 }
            ReleaseDate -> tracks.sortedBy { it.releaseDate?.epochTimeMs ?: Long.MIN_VALUE }
            DateAdded -> tracks.sortedBy { it.playlistAddedDate?.epochTimeMs ?: Long.MIN_VALUE }
        }
        return if (reversed) sorted.asReversed() else sorted
    }
}
