package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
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
import dev.echodesktop.core.extensions.ExtensionCalls.getAs

/**
 * Port of Echo's built-in "Unified" extension: one place for every music extension.
 * Home, search and library show one tab per extension; every item is tagged with the
 * extension it comes from so that opening or playing it is routed back to that extension.
 */
class UnifiedExtension(private val others: () -> List<MusicExtension>) :
    ExtensionClient, HomeFeedClient, SearchFeedClient, LibraryFeedClient, TrackClient, AlbumClient, ArtistClient,
    PlaylistClient, RadioClient, LyricsClient, ShareClient, LikeClient {

    override suspend fun getSettingItems(): List<Setting> = emptyList()
    override fun setSettings(settings: Settings) = Unit // No settings of its own.

    private fun sources() = others().filter { it.isEnabled && it.id != ID }

    private fun source(item: EchoMediaItem): MusicExtension = source(item.extras[KEY] ?: throw ClientException.NotSupported("Unknown source of ${item.title}"))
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
    override suspend fun loadLibraryFeed() = tabbedFeed<LibraryFeedClient> { loadLibraryFeed() }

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
    override suspend fun loadPlaylist(playlist: Playlist): Playlist = route(playlist) { ext -> ext.getAs<PlaylistClient, Playlist> { loadPlaylist(playlist) }.getOrThrow().tag(ext.id) as Playlist }
    override suspend fun loadTracks(playlist: Playlist): Feed<Track> = route(playlist) { ext -> ext.getAs<PlaylistClient, Feed<Track>> { loadTracks(playlist) }.getOrThrow().taggedTracks(ext.id) }
    override suspend fun loadFeed(playlist: Playlist): Feed<Shelf>? = route(playlist) { ext -> ext.getAs<PlaylistClient, Feed<Shelf>?> { loadFeed(playlist) }.getOrThrow()?.tagged(ext.id) }
    override suspend fun loadRadio(radio: Radio): Radio = route(radio) { ext -> ext.getAs<RadioClient, Radio> { loadRadio(radio) }.getOrThrow().tag(ext.id) as Radio }
    override suspend fun loadTracks(radio: Radio): Feed<Track> = route(radio) { ext -> ext.getAs<RadioClient, Feed<Track>> { loadTracks(radio) }.getOrThrow().taggedTracks(ext.id) }
    override suspend fun radio(item: EchoMediaItem, context: EchoMediaItem?): Radio =
        route(item) { ext -> ext.getAs<RadioClient, Radio> { radio(item, context) }.getOrThrow().tag(ext.id) as Radio }
    override suspend fun onShare(item: EchoMediaItem): String = route(item) { ext -> ext.getAs<ShareClient, String> { onShare(item) }.getOrThrow() }
    override suspend fun likeItem(item: EchoMediaItem, shouldLike: Boolean) = route(item) { ext -> ext.getAs<LikeClient, Unit> { likeItem(item, shouldLike) }.getOrThrow() }
    override suspend fun isItemLiked(item: EchoMediaItem): Boolean = route(item) { ext -> ext.getAs<LikeClient, Boolean> { isItemLiked(item) }.getOrThrow() }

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

        val metadata = Metadata(
            className = UnifiedExtension::class.java.name, path = "", importType = ImportType.BuiltIn, type = ExtensionType.MUSIC,
            id = ID, name = "Unified", version = "1.0",
            description = "All your music extensions in one place", author = "Echo Desktop",
        )

        private fun Map<String, String>.withSource(id: String) = if (this[KEY] == id) this else this + (KEY to id)

        fun Artist.tagArtist(id: String) = copy(extras = extras.withSource(id))

        fun Track.tag(id: String): Track = copy(
            extras = extras.withSource(id),
            album = album?.let { it.tag(id) as Album },
            artists = artists.map { it.tagArtist(id) },
            streamables = streamables.map { it.copy(extras = it.extras.withSource(id)) },
        )

        fun EchoMediaItem.tag(id: String): EchoMediaItem = when (this) {
            is Track -> tag(id)
            is Album -> copy(extras = extras.withSource(id), artists = artists.map { it.tagArtist(id) })
            is Artist -> tagArtist(id)
            is Playlist -> copy(extras = extras.withSource(id), authors = authors.map { it.tagArtist(id) })
            is Radio -> copy(extras = extras.withSource(id), authors = authors.map { it.tagArtist(id) })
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
