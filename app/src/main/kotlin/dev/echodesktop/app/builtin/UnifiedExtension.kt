package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SaveClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.DownloadContext
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Tab
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.library.SavedItems
import dev.echodesktop.core.library.StoredPlaylist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Port of Echo's built-in "Unified" extension: one place for every music extension.
 * Home, search and library show one tab per extension; every item is tagged with the
 * extension it comes from so that opening or playing it is routed back to that extension.
 *
 * It also has playlists and liked tracks of its own ([store]), which can mix every service.
 * The playlists of the services are shown read-only here, as on Android.
 */
class UnifiedExtension(
    private val store: PlaylistStore,
    private val saved: SavedItems,
    /** What has been downloaded, the oldest first. */
    private val downloads: () -> List<DownloadContext> = { emptyList() },
    /** Current details of a stored track of the Offline extension. */
    private val localTrack: (Track) -> Track = { it },
    private val others: () -> List<MusicExtension>,
) :
    ExtensionClient, HomeFeedClient, SearchFeedClient, LibraryFeedClient, TrackClient, AlbumClient, ArtistClient,
    PlaylistEditCoverClient, RadioClient, LyricsClient, ShareClient, LikeClient, SaveClient {

    private val log = LoggerFactory.getLogger(UnifiedExtension::class.java)
    private val playlists = LocalPlaylists(store, mapOf(KEY to ID), isLocal = ::isOnDisk, refresh = ::current)

    private fun current(track: Track) = if (track.extras[KEY] == OfflineExtension.ID) localTrack(track).tag(OfflineExtension.ID) else track
    private fun isOnDisk(track: Track) = track.extras[OfflineExtension.KEY_LOCAL] == "true" ||
        downloads().any { it.track.id == track.id && sourceOf(it.extensionId, it.track) == track.extras[KEY] }

    override suspend fun getSettingItems(): List<Setting> = emptyList()
    override fun setSettings(settings: Settings) = Unit // No settings of its own.

    private fun sources() = others().filter { it.isEnabled && it.id != ID }

    private fun source(item: EchoMediaItem): MusicExtension = source(item.extras[KEY] ?: throw ClientException.NotSupported("Unknown source of ${item.title}"))
    private fun sourceOrNull(item: EchoMediaItem) = sources().find { it.id == item.extras[KEY] }
    private fun source(id: String): MusicExtension =
        sources().find { it.id == id } ?: throw ClientException.NotSupported("The extension '$id' is disabled or not installed")

    /** Feed with one tab per extension implementing [C]. */
    private inline fun <reified C> tabbedFeed(crossinline load: suspend C.() -> Feed<Shelf>): Feed<Shelf> {
        val list = sources()
        val tabs = list.map { Tab(it.id, it.name) }
        return Feed(tabs) { tab ->
            val ext = list.find { it.id == tab?.id } ?: list.firstOrNull() ?: throw ClientException.NotSupported("No music extension is enabled")
            val feed = ext.getAs<C, Feed<Shelf>> { load() }.getOrThrow().tagged(ext.id)
            feed.getPagedData(feed.notSortTabs.firstOrNull())
        }
    }

    override suspend fun loadHomeFeed() = tabbedFeed<HomeFeedClient> { loadHomeFeed() }
    override suspend fun loadSearchFeed(query: String) = tabbedFeed<SearchFeedClient> { loadSearchFeed(query) }

    /** What Unified keeps itself first (as on Android: saved, downloads, playlists), then one tab per extension. */
    override suspend fun loadLibraryFeed(): Feed<Shelf> {
        val services = tabbedFeed<LibraryFeedClient> { loadLibraryFeed() }
        return Feed(listOf(Tab(ID, tr("My playlists"))) + services.tabs) { tab ->
            if (tab == null || tab.id == ID) ownLibrary().toFeed<Shelf>().getPagedData(null)
            else services.getPagedData(tab)
        }
    }

    private suspend fun ownLibrary(): List<Shelf> = listOf(
        Shelf.Category("saved", tr("Saved"), itemsFeed { saved.all().map { if (it is Track) current(it) else it } }),
        Shelf.Category("downloads", tr("Downloads"), itemsFeed(::downloadedItems)),
    ) + playlists.all().map { it.toShelf() }

    /** Read when the page is opened, with a tab per kind of item if there are several. */
    private suspend fun itemsFeed(load: () -> List<EchoMediaItem>): Feed<Shelf> {
        fun kind(item: EchoMediaItem) = when (item) {
            is Track -> "Tracks"
            is Album -> "Albums"
            is Artist -> "Artists"
            is Playlist -> "Playlists"
            is Radio -> "Radio"
        }
        val kinds = withContext(Dispatchers.IO) { load() }.map(::kind).distinct()
        val tabs = if (kinds.size < 2) emptyList() else listOf(Tab("", tr("All"))) + kinds.map { Tab(it, tr(it)) }
        return Feed(tabs) { tab ->
            val shown = withContext(Dispatchers.IO) { load() }.filter { tab == null || tab.id.isEmpty() || kind(it) == tab.id }
            shown.map { it.toShelf() }.toFeed<Shelf>().getPagedData(null)
        }
    }

    /** Albums and playlists that were downloaded, and tracks downloaded on their own; the latest first. */
    private fun downloadedItems(): List<EchoMediaItem> = downloads().asReversed()
        .map { done -> (done.context ?: done.track).let { if (KEY in it.extras) it else it.tag(done.extensionId) } }
        .distinctBy(::itemKey)

    /**
     * Files a finished download in the playlist of the album or playlist it was part of, as on
     * Android; [all] are the downloads known, to put the tracks in their order.
     */
    suspend fun addDownload(done: DownloadContext, all: List<DownloadContext>) {
        val origin = done.context ?: return
        if (origin is Track || origin is Playlist && playlists.owns(origin)) return // Already a playlist here.
        fun key(context: DownloadContext) = context.context?.let { sourceOf(context.extensionId, it) + "\u0000" + it.id }
        val originKey = key(done) ?: return
        fun tagged(context: DownloadContext) = context.track.tag(sourceOf(context.extensionId, context.track))
        val order = all.filter { key(it) == originKey }.associate { trackKey(tagged(it)) to it.sortOrder }
        val model = StoredPlaylist("", origin.title, tr("Downloaded"), image = origin.cover)
        withContext(Dispatchers.IO) { store.collect(originKey, model, tagged(done)) { order[trackKey(it)] } }
    }

    // Kept here for items of any service, as on Android.
    override suspend fun saveToLibrary(item: EchoMediaItem, shouldSave: Boolean) {
        if (shouldSave) source(item) // Refuses an item whose source is unknown.
        withContext(Dispatchers.IO) { saved.set(item, shouldSave) }
    }
    override suspend fun isItemSaved(item: EchoMediaItem): Boolean = withContext(Dispatchers.IO) { saved.contains(item) }

    override suspend fun loadTrack(track: Track, isDownload: Boolean): Track {
        val ext = source(track)
        return ext.getAs<TrackClient, Track> { loadTrack(track, isDownload) }.getOrThrow().tag(ext.id)
    }

    override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media {
        val ext = source(streamable.extras[KEY] ?: throw ClientException.NotSupported("Unknown source"))
        return ext.getAs<TrackClient, Streamable.Media> { loadStreamableMedia(streamable.copy(extras = streamable.extras - KEY), isDownload) }.getOrThrow()
    }

    override suspend fun loadFeed(track: Track): Feed<Shelf>? = route(track) { ext -> ext.getAs<TrackClient, Feed<Shelf>?> { loadFeed(track) }.getOrThrow()?.tagged(ext.id) }
    override suspend fun loadAlbum(album: Album): Album = route(album) { ext -> ext.getAs<AlbumClient, Album> { loadAlbum(album) }.getOrThrow().tag(ext.id) as Album }
    override suspend fun loadTracks(album: Album): Feed<Track>? = route(album) { ext -> ext.getAs<AlbumClient, Feed<Track>?> { loadTracks(album) }.getOrThrow()?.taggedTracks(ext.id) }
    override suspend fun loadFeed(album: Album): Feed<Shelf>? = route(album) { ext -> ext.getAs<AlbumClient, Feed<Shelf>?> { loadFeed(album) }.getOrThrow()?.tagged(ext.id) }
    override suspend fun loadArtist(artist: Artist): Artist = route(artist) { ext -> ext.getAs<ArtistClient, Artist> { loadArtist(artist) }.getOrThrow().tag(ext.id) as Artist }
    override suspend fun loadFeed(artist: Artist): Feed<Shelf> = route(artist) { ext -> ext.getAs<ArtistClient, Feed<Shelf>> { loadFeed(artist) }.getOrThrow().tagged(ext.id) }
    override suspend fun loadPlaylist(playlist: Playlist): Playlist =
        if (playlists.owns(playlist)) playlists.load(playlist) else route(playlist) { ext -> ext.getAs<PlaylistClient, Playlist> { loadPlaylist(playlist) }.getOrThrow().tag(ext.id) as Playlist }
    override suspend fun loadTracks(playlist: Playlist): Feed<Track> =
        if (playlists.owns(playlist)) playlists.tracks(playlist).toFeed() else route(playlist) { ext -> ext.getAs<PlaylistClient, Feed<Track>> { loadTracks(playlist) }.getOrThrow().taggedTracks(ext.id) }
    override suspend fun loadFeed(playlist: Playlist): Feed<Shelf>? =
        if (playlists.owns(playlist)) null else route(playlist) { ext -> ext.getAs<PlaylistClient, Feed<Shelf>?> { loadFeed(playlist) }.getOrThrow()?.tagged(ext.id) }
    override suspend fun loadRadio(radio: Radio): Radio = route(radio) { ext -> ext.getAs<RadioClient, Radio> { loadRadio(radio) }.getOrThrow().tag(ext.id) as Radio }
    override suspend fun loadTracks(radio: Radio): Feed<Track> = route(radio) { ext -> ext.getAs<RadioClient, Feed<Track>> { loadTracks(radio) }.getOrThrow().taggedTracks(ext.id) }
    override suspend fun radio(item: EchoMediaItem, context: EchoMediaItem?): Radio =
        route(item) { ext -> ext.getAs<RadioClient, Radio> { radio(item, context) }.getOrThrow().tag(ext.id) as Radio }
    override suspend fun onShare(item: EchoMediaItem): String = route(item) { ext -> ext.getAs<ShareClient, String> { onShare(item) }.getOrThrow() }

    override suspend fun listEditablePlaylists(track: Track?): List<Pair<Playlist, Boolean>> = playlists.editable(track)
    override suspend fun createPlaylist(title: String, description: String?): Playlist = playlists.create(title, description)
    override suspend fun deletePlaylist(playlist: Playlist) = playlists.delete(own(playlist))
    override suspend fun editPlaylistMetadata(playlist: Playlist, title: String, description: String?) = playlists.edit(own(playlist), title, description)
    override suspend fun editPlaylistCover(playlist: Playlist, cover: File?) = playlists.setCover(own(playlist), cover)
    override suspend fun addTracksToPlaylist(playlist: Playlist, tracks: List<Track>, index: Int, new: List<Track>) {
        // A track without its source could never be played again.
        new.find { KEY !in it.extras }?.let { throw ClientException.NotSupported("Unknown source of ${it.title}") }
        playlists.add(own(playlist), index, new)
    }
    override suspend fun removeTracksFromPlaylist(playlist: Playlist, tracks: List<Track>, indexes: List<Int>) = playlists.remove(own(playlist), tracks, indexes)
    override suspend fun moveTrackInPlaylist(playlist: Playlist, tracks: List<Track>, fromIndex: Int, toIndex: Int) =
        playlists.move(own(playlist), tracks, fromIndex, toIndex)

    private fun own(playlist: Playlist) = playlist.also {
        if (!playlists.owns(it)) throw ClientException.NotSupported(tr("Open this playlist in its own service to edit it"))
    }

    /**
     * Likes are kept here, for tracks of any service, as on Android. They are also passed on to
     * the service when it has likes: a refusal there (not signed in…) does not lose the like, but
     * a like that the service would not remove is reported, since the track stays liked.
     */
    override suspend fun likeItem(item: EchoMediaItem, shouldLike: Boolean) {
        if (item !is Track) throw ClientException.NotSupported(tr("Only tracks can be liked"))
        if (shouldLike) source(item) // Refuses a track whose source is unknown.
        playlists.setLiked(item, shouldLike)
        val ext = sourceOrNull(item) ?: return
        ext.getIf<LikeClient, Unit> { likeItem(item, shouldLike) }.onFailure {
            if (it is CancellationException || !shouldLike) throw it
            log.warn("{} did not record a like: {}", ext.id, it.javaClass.simpleName)
        }
    }

    override suspend fun isItemLiked(item: EchoMediaItem): Boolean {
        if (item !is Track) return false
        return playlists.isLiked(item) || sourceOrNull(item)?.getIf<LikeClient, Boolean> { isItemLiked(item) }?.getOrNull() == true
    }

    override suspend fun searchTrackLyrics(clientId: String, track: Track): Feed<Lyrics> =
        route(track) { ext ->
            val feed = ext.getAs<LyricsClient, Feed<Lyrics>> { searchTrackLyrics(ext.id, track) }.getOrThrow()
            Feed(feed.tabs) { tab ->
                val data = feed.getPagedData(tab)
                data.copy(pagedData = data.pagedData.map { r -> r.getOrThrow().map { it.copy(extras = it.extras.withSource(ext.id)) } })
            }
        }
    override suspend fun loadLyrics(lyrics: Lyrics): Lyrics {
        val ext = source(lyrics.extras[KEY] ?: throw ClientException.NotSupported("Unknown source"))
        return ext.getAs<LyricsClient, Lyrics> { loadLyrics(lyrics) }.getOrThrow()
    }

    private suspend fun <R> route(item: EchoMediaItem, block: suspend (MusicExtension) -> R): R = block(source(item))

    companion object {
        const val ID = "unified"
        /** Extra added to every item: id of the extension that produced it. */
        const val KEY = "unified_extension_id"

        /** The extension an item met in [extensionId] comes from: Unified shows those of the others. */
        fun sourceOf(extensionId: String, item: EchoMediaItem): String =
            if (extensionId == ID) item.extras[KEY] ?: ID else extensionId

        fun itemKey(item: EchoMediaItem) = "${item.extras[KEY]}\u0000${item.javaClass.simpleName}\u0000${item.id}"

        /** Two services can use the same id for different tracks. */
        fun trackKey(track: Track) = "${track.extras[KEY]}\u0000${track.id}"

        val metadata = Metadata(
            className = UnifiedExtension::class.java.name, path = "", importType = ImportType.BuiltIn, type = ExtensionType.MUSIC,
            id = ID, name = "Unified", version = "1.0",
            description = "All your music extensions in one place", author = "Echo Desktop",
        )

        private fun Map<String, String>.withSource(id: String) = if (this[KEY] == id) this else this + (KEY to id)

        fun Artist.tagArtist(id: String) = copy(isSaveable = true, extras = extras.withSource(id))

        fun Track.tag(id: String): Track = copy(
            isSaveable = true,
            extras = extras.withSource(id),
            album = album?.let { it.tag(id) as Album },
            artists = artists.map { it.tagArtist(id) },
            streamables = streamables.map { it.copy(extras = it.extras.withSource(id)) },
        )

        fun EchoMediaItem.tag(id: String): EchoMediaItem = when (this) {
            is Track -> tag(id)
            is Album -> copy(isSaveable = true, extras = extras.withSource(id), artists = artists.map { it.tagArtist(id) })
            is Artist -> tagArtist(id)
            // Read-only here: only the playlists of Unified itself are edited in Unified.
            is Playlist -> copy(isEditable = false, isSaveable = true, extras = extras.withSource(id), authors = authors.map { it.tagArtist(id) })
            is Radio -> copy(isSaveable = true, extras = extras.withSource(id), authors = authors.map { it.tagArtist(id) })
        }

        fun Shelf.tag(id: String): Shelf = when (this) {
            is Shelf.Item -> Shelf.Item(media.tag(id))
            is Shelf.Category -> copy(feed = feed?.tagged(id), extras = extras.withSource(id))
            is Shelf.Lists.Items -> copy(list = list.map { it.tag(id) }, more = more?.tagged(id))
            is Shelf.Lists.Tracks -> copy(list = list.map { it.tag(id) }, more = more?.tagged(id))
            is Shelf.Lists.Categories -> copy(list = list.map { it.tag(id) as Shelf.Category }, more = more?.tagged(id))
        }

        fun Feed<Shelf>.tagged(id: String): Feed<Shelf> = Feed(tabs) { tab ->
            val data = getPagedData(tab)
            data.copy(pagedData = data.pagedData.map { result -> result.getOrThrow().map { it.tag(id) } })
        }

        fun Feed<Track>.taggedTracks(id: String): Feed<Track> = Feed(tabs) { tab ->
            val data = getPagedData(tab)
            data.copy(
                pagedData = data.pagedData.map { result -> result.getOrThrow().map { it.tag(id) } },
                buttons = data.buttons?.let { b -> b.copy(customTrackList = b.customTrackList?.map { it.tag(id) }) },
            )
        }
    }
}
