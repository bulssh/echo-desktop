package dev.echodesktop.app.ui.components

import androidx.compose.runtime.compositionLocalOf

/** What is on disk: downloaded track ids and the ids of downloaded albums / playlists. */
data class Availability(val tracks: Set<String> = emptySet(), val collections: Set<String> = emptySet()) {
    fun isLocal(id: String, collection: Boolean) = if (collection) id in collections else id in tracks

    /** Downloaded, or a file of the local library (Offline extension, also inside Unified). */
    fun isLocal(item: dev.brahmkshatriya.echo.common.models.EchoMediaItem) =
        item.extras[dev.echodesktop.app.builtin.OfflineExtension.KEY_LOCAL] == "true" ||
            isLocal(item.id, item !is dev.brahmkshatriya.echo.common.models.Track)
}

val LocalAvailability = compositionLocalOf { Availability() }

