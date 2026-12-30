package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.helpers.Page
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.PlaylistCovers
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.extensions.WholeList.loadWhole

/**
 * The liked tracks of a service as a playlist, when its extension lists them in the library but does not
 * give the playlist that holds them (Deezer). The extension does not know this one: every call for the
 * tracks of a playlist goes through [playlistTracks].
 */
internal object LikedTracks {
    private const val ID = "echo:liked"
    private const val TAB = "tracks"

    fun owns(item: EchoMediaItem) = item is Playlist && item.id == ID

    fun playlist() = Playlist(
        id = ID, title = if (I18n.language == "fr") "Coups de cœur" else tr("Liked tracks"), isEditable = false, cover = PlaylistCovers.liked(),
        isRadioSupported = false, isFollowable = false, isSaveable = false, isLikeable = false, isHideable = false, isShareable = false,
    )

    /** Whether [library] has a tab with the liked tracks. */
    fun isIn(library: Feed<Shelf>) = library.notSortTabs.any { it.id == TAB }

    /** Every track of [playlist]: of the extension, or the liked ones. */
    suspend fun MusicExtension.playlistTracks(playlist: Playlist): Result<List<Track>> =
        if (!owns(playlist)) getAs<PlaylistClient, List<Track>> { loadTracks(loadPlaylist(playlist)).loadWhole() }
        else getAs<LibraryFeedClient, List<Track>> {
            val feed = loadLibraryFeed()
            val tab = feed.notSortTabs.find { it.id == TAB } ?: return@getAs emptyList()
            val shelves = feed.getPagedData(tab).pagedData
            PagedData.Continuous { next -> shelves.loadPage(next).let { Page(tracksIn(it.data), it.continuation) } }.toFeed().loadWhole()
        }

    internal fun tracksIn(shelves: List<Shelf>): List<Track> = shelves.flatMap { shelf ->
        when (shelf) {
            is Shelf.Lists.Tracks -> shelf.list
            is Shelf.Lists.Items -> shelf.list.filterIsInstance<Track>()
            is Shelf.Item -> listOfNotNull(shelf.media as? Track)
            else -> emptyList()
        }
    }.distinctBy { it.id }
}
