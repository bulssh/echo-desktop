package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient
import dev.brahmkshatriya.echo.common.clients.QuickSearchClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SaveClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.library.SavedItems
import dev.echodesktop.youtube.YoutubeCatalog
import dev.echodesktop.youtube.YoutubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Built-in YouTube source. The music comes from [music]; without an account, the likes, the
 * playlists and the saved albums are kept on this computer.
 */
class YoutubeExtension private constructor(
    private val music: YoutubeMusic,
    private val playlists: LocalPlaylists,
    private val saved: SavedItems,
) : ExtensionClient, HomeFeedClient by music, QuickSearchClient by music, TrackClient by music, AlbumClient by music, ArtistClient by music,
    RadioClient by music, ShareClient by music, LibraryFeedClient, PlaylistEditCoverClient, LikeClient, SaveClient {

    override suspend fun getSettingItems(): List<Setting> = emptyList()
    override fun setSettings(settings: Settings) = Unit // Nothing to set.

    override suspend fun loadLibraryFeed(): Feed<Shelf> {
        val kept = withContext(Dispatchers.IO) { saved.all() }
        return (playlists.all() + kept).map { it.toShelf() }.toFeed()
    }

    override suspend fun loadPlaylist(playlist: Playlist): Playlist =
        if (playlists.owns(playlist)) playlists.load(playlist) else music.loadPlaylist(playlist)

    override suspend fun loadTracks(playlist: Playlist): Feed<Track> =
        if (playlists.owns(playlist)) playlists.tracks(playlist).toFeed() else music.loadTracks(playlist)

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
        const val ID = "youtube"

        operator fun invoke(catalog: YoutubeCatalog, store: PlaylistStore, saved: SavedItems): YoutubeExtension {
            val playlists = LocalPlaylists(store)
            val music = YoutubeMusic(catalog, ::tr) {
                withContext(Dispatchers.IO) { store.find(PlaylistStore.LIKED)?.tracks.orEmpty() }
            }
            return YoutubeExtension(music, playlists, saved)
        }

        fun itemKey(item: EchoMediaItem) = "${item.javaClass.simpleName}\u0000${item.id}"

        val metadata = Metadata(
            className = YoutubeExtension::class.java.name, path = "", importType = ImportType.BuiltIn, type = ExtensionType.MUSIC,
            id = ID, name = "YouTube", version = "1.0", description = "Music and videos of YouTube, without an account", author = "Echo Tube",
        )

        val lyricsMetadata = Metadata(
            className = "dev.echodesktop.youtube.LrcLibLyrics", path = "", importType = ImportType.BuiltIn, type = ExtensionType.LYRICS,
            id = "lrclib", name = "LRCLIB", version = "1.0", description = "Synced lyrics from the open database lrclib.net", author = "Echo Tube",
        )
    }
}
