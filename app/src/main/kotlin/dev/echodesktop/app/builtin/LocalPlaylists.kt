package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Date
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toResourceUriImageHolder
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.library.StoredPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Playlists and likes kept on this computer, as the clients of an extension see them.
 * Shared by Offline (local files) and Unified (tracks of any service).
 *
 * [extras] are set on every playlist; [refresh] gives the current details of a stored track
 * and must keep its id.
 */
class LocalPlaylists(
    private val store: PlaylistStore,
    private val extras: Map<String, String> = emptyMap(),
    private val hasRadio: Boolean = false,
    private val isLocal: (Track) -> Boolean = { it.extras[OfflineExtension.KEY_LOCAL] == "true" },
    private val refresh: (Track) -> Track = { it },
) {
    fun owns(playlist: Playlist) = playlist.extras[KEY_OWN] == "true"

    suspend fun all(): List<Playlist> = io { store.all().map { it.toPlaylist() } }

    suspend fun editable(track: Track?): List<Pair<Playlist, Boolean>> = io {
        store.all().map { it.toPlaylist() to (track != null && store.contains(it, track)) }
    }

    suspend fun load(playlist: Playlist): Playlist = io { stored(playlist).toPlaylist() }
    suspend fun tracks(playlist: Playlist): List<Track> = io { stored(playlist).tracks.map(refresh) }

    suspend fun create(title: String, description: String?): Playlist = io { store.create(title, description).toPlaylist() }
    suspend fun edit(playlist: Playlist, title: String, description: String?) {
        checkNotLiked(playlist)
        io { store.edit(playlist.id, title, description) }
    }

    suspend fun setCover(playlist: Playlist, cover: File?) { io { store.setCover(playlist.id, cover) } }

    suspend fun delete(playlist: Playlist) {
        checkNotLiked(playlist)
        io { store.delete(playlist.id) }
    }

    suspend fun add(playlist: Playlist, index: Int, new: List<Track>) { io { store.add(playlist.id, index, new) } }
    suspend fun remove(playlist: Playlist, tracks: List<Track>, indexes: List<Int>) { io { store.remove(playlist.id, tracks, indexes) } }
    suspend fun move(playlist: Playlist, tracks: List<Track>, from: Int, to: Int) { io { store.move(playlist.id, tracks, from, to) } }

    suspend fun setLiked(track: Track, liked: Boolean) = io { store.setLiked(track, liked) }
    suspend fun isLiked(track: Track): Boolean = io { store.isLiked(track) }

    private fun checkNotLiked(playlist: Playlist) {
        if (isFixed(playlist)) throw ClientException.NotSupported(tr("The liked tracks playlist cannot be renamed or deleted"))
    }

    private fun stored(playlist: Playlist): StoredPlaylist =
        store.find(playlist.id) ?: throw ClientException.NotSupported(tr("This playlist no longer exists"))

    private fun StoredPlaylist.toPlaylist(): Playlist {
        val liked = id == PlaylistStore.LIKED
        val local = tracks.all(isLocal)
        return Playlist(
            id = id,
            title = if (liked) tr("Liked tracks") else title,
            isEditable = true,
            cover = store.coverFile(this)?.toURI()?.toString()?.toResourceUriImageHolder() ?: image ?: firstCover(tracks),
            trackCount = tracks.size.toLong(),
            duration = tracks.sumOf { it.duration ?: 0 }.takeIf { it > 0 },
            creationDate = created.takeIf { it > 0 }?.let { Date(it) },
            description = description,
            extras = extras + (KEY_OWN to "true") + (if (local) mapOf(OfflineExtension.KEY_LOCAL to "true") else emptyMap()),
            isRadioSupported = hasRadio, isSaveable = false, isShareable = false,
        )
    }

    private fun firstCover(tracks: List<Track>): ImageHolder? =
        tracks.asSequence().take(10).firstNotNullOfOrNull { refresh(it).cover }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        /** Extra of the playlists kept here, as opposed to those of a service shown in Unified. */
        private const val KEY_OWN = "echo_own_playlist"

        /** The liked tracks: their playlist can be edited but not renamed or deleted. */
        fun isFixed(playlist: Playlist) = playlist.extras[KEY_OWN] == "true" && playlist.id == PlaylistStore.LIKED
    }
}
