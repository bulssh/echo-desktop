package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient
import dev.brahmkshatriya.echo.common.clients.SaveClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.library.SavedItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The library of a service used without an account: the likes, the playlists and the saved albums are kept on this
 * computer. The playlists of the service itself come from [remote]; [more] is shown after what is kept here.
 */
class DeviceLibrary(
    store: PlaylistStore,
    private val saved: SavedItems,
    private val remote: PlaylistClient,
    private val more: suspend () -> List<Shelf> = { emptyList() },
) : LibraryFeedClient, PlaylistEditCoverClient, LikeClient, SaveClient {
    private val playlists = LocalPlaylists(store)

    override suspend fun loadLibraryFeed(): Feed<Shelf> {
        val kept = withContext(Dispatchers.IO) { saved.all() }
        return ((playlists.all() + kept).map { it.toShelf() } + more()).toFeed()
    }

    override suspend fun loadPlaylist(playlist: Playlist): Playlist =
        if (playlists.owns(playlist)) playlists.load(playlist) else remote.loadPlaylist(playlist)

    override suspend fun loadTracks(playlist: Playlist): Feed<Track> =
        if (playlists.owns(playlist)) playlists.tracks(playlist).toFeed() else remote.loadTracks(playlist)

    override suspend fun loadFeed(playlist: Playlist): Feed<Shelf>? = null

    override suspend fun listEditablePlaylists(track: Track?): List<Pair<Playlist, Boolean>> = playlists.editable(track)
    override suspend fun createPlaylist(title: String, description: String?): Playlist = playlists.create(title, description)
    override suspend fun deletePlaylist(playlist: Playlist) = playlists.delete(own(playlist))
    override suspend fun editPlaylistMetadata(playlist: Playlist, title: String, description: String?) = playlists.edit(own(playlist), title, description)
    override suspend fun editPlaylistCover(playlist: Playlist, cover: File?) = playlists.setCover(own(playlist), cover)
    override suspend fun addTracksToPlaylist(playlist: Playlist, tracks: List<Track>, index: Int, new: List<Track>) = playlists.add(own(playlist), index, new)
    override suspend fun removeTracksFromPlaylist(playlist: Playlist, tracks: List<Track>, indexes: List<Int>) = playlists.remove(own(playlist), tracks, indexes)
    override suspend fun moveTrackInPlaylist(playlist: Playlist, tracks: List<Track>, fromIndex: Int, toIndex: Int) =
        playlists.move(own(playlist), tracks, fromIndex, toIndex)

    private fun own(playlist: Playlist) = playlist.also {
        if (!playlists.owns(it)) throw ClientException.NotSupported(tr("Only your own playlists can be edited"))
    }

    override suspend fun likeItem(item: EchoMediaItem, shouldLike: Boolean) {
        if (item !is Track) throw ClientException.NotSupported(tr("Only tracks can be liked"))
        playlists.setLiked(item, shouldLike)
    }

    override suspend fun isItemLiked(item: EchoMediaItem): Boolean = item is Track && playlists.isLiked(item)

    override suspend fun saveToLibrary(item: EchoMediaItem, shouldSave: Boolean) = withContext(Dispatchers.IO) { saved.set(item, shouldSave) }
    override suspend fun isItemSaved(item: EchoMediaItem): Boolean = withContext(Dispatchers.IO) { saved.contains(item) }

    companion object {
        fun itemKey(item: EchoMediaItem) = "${item.javaClass.simpleName}\u0000${item.id}"
    }
}
