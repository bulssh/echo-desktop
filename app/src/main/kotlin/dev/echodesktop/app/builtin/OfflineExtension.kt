package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Media.Companion.toServerMedia
import dev.brahmkshatriya.echo.common.models.Tab
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.SettingSlider
import dev.brahmkshatriya.echo.common.settings.SettingTextInput
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.app.builtin.UnifiedExtension.Companion.tag
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.library.SavedItems
import dev.echodesktop.core.playback.mix.MixCandidate
import dev.echodesktop.core.playback.mix.MixQuery
import dev.echodesktop.core.playback.mix.MixSource
import dev.echodesktop.core.playback.mix.TrackFeatures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.io.File
import dev.echodesktop.app.i18n.tr

/**
 * Built-in extension for music files on this computer (desktop equivalent of Echo's
 * MediaStore-based "Offline" extension).
 */
class OfflineExtension(
    private val library: LocalLibrary,
    private val defaultFolder: File,
    private val playlistStore: PlaylistStore,
    /** Playlists of Unified, which can hold local tracks too. */
    private val mixedPlaylistStore: PlaylistStore? = null,
    private val savedItems: SavedItems? = null,
) : ExtensionClient, HomeFeedClient, SearchFeedClient, LibraryFeedClient, TrackClient, AlbumClient, ArtistClient, RadioClient,
    PlaylistEditCoverClient, LikeClient {

    private lateinit var settings: Settings
    /** Folders and filters of the last scan: a change in the settings is applied at the next page opened. */
    @Volatile private var scannedWith: ScanOptions? = null
    private val scanLock = Mutex()
    private val watcher = LibraryWatcher()

    private data class ScanOptions(val folders: List<File>, val excluded: List<String>, val minDurationMs: Long)

    override suspend fun getSettingItems(): List<Setting> = listOf(
        SettingTextInput(tr("Music folders"), KEY_FOLDERS, tr("Folders to scan, separated by ';'"), defaultFolder.absolutePath),
        SettingTextInput(tr("Excluded folder keywords"), KEY_EXCLUDED, tr("Folders whose name contains one of these words (separated by ';') are ignored"), ""),
        SettingSlider(tr("Minimum duration (seconds)"), KEY_MIN_DURATION, tr("Shorter files are hidden"), 10, 0, 120, 12),
    )

    override fun setSettings(settings: Settings) {
        this.settings = settings
    }

    override suspend fun onExtensionSelected() = ensureScanned(force = false)

    suspend fun ensureScanned(force: Boolean) = withContext(Dispatchers.IO) {
        val folders = (settings.getString(KEY_FOLDERS) ?: defaultFolder.absolutePath)
            .split(';').map { it.trim() }.filter { it.isNotEmpty() }.map(::File)
        val excluded = settings.getString(KEY_EXCLUDED).orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val min = (settings.getInt(KEY_MIN_DURATION) ?: 10) * 1000L
        val options = ScanOptions(folders, excluded, min)
        scanLock.withLock {
            // Read before the scan: a file added while it runs is found by the next one.
            val filesChanged = watcher.takeChange()
            if (options == scannedWith && !force && !filesChanged) return@withLock
            if (options.folders != scannedWith?.folders) watcher.watch(folders)
            library.scan(folders, excluded, min)
            followMovedFiles()
            scannedWith = options
        }
    }

    /** Track for a file opened from the explorer (may be outside the music folders). */
    suspend fun trackForFile(file: File): Track? = withContext(Dispatchers.IO) { library.read(file)?.toTrack() }

    /**
     * TrackMix candidates from the local library: files sharing an artist or a genre with the mix.
     * For a local seed a random sample is added so untagged libraries still get a mix.
     */
    suspend fun mixCandidates(query: MixQuery): List<MixCandidate> = withContext(Dispatchers.IO) {
        ensureScanned(false)
        val all = library.tracks
        val matching = all.filter { t ->
            TrackFeatures.artistNames(listOf(t.artist, t.albumArtist)).any { it in query.artists } ||
                TrackFeatures.genreTokens(listOfNotNull(t.genre)).any { it in query.genres }
        }
        val matched = matching.mapTo(HashSet()) { it.path }
        val extra = if (query.seed.extensionId == ID) all.filter { it.path !in matched }.shuffled().take(60) else emptyList()
        (matching.shuffled().take(query.limit) + extra).map { MixCandidate(ID, it.toTrack(), MixSource.Local) }
    }

    private fun LocalTrack.toTrack() = Track(
        id = path,
        title = title,
        artists = artistsOf(artist).map { Artist(ARTIST_PREFIX + it, artistName(it)) },
        album = Album(ALBUM_PREFIX + albumKey(), album, cover = cover(), artists = listOf(Artist(ARTIST_PREFIX + albumArtist, artistName(albumArtist))),
            extras = LOCAL_EXTRAS),
        cover = cover(),
        duration = durationMs,
        genres = listOfNotNull(genre),
        albumOrderNumber = trackNumber,
        albumDiscNumber = discNumber,
        streamables = listOf(Streamable.server(path, 0, path.substringAfterLast('.').uppercase())),
        isLikeable = true, isHideable = false, isShareable = false, isSaveable = false,
        extras = LOCAL_EXTRAS + (KEY_ARTIST_TAG to artist),
    )

    private fun LocalTrack.cover() = LocalCovers.imageFor(albumKey(), path)

    /** Cover of a track of this extension saved without one (an older saved queue). */
    fun coverOf(track: Track): ImageHolder? {
        val albumKey = track.album?.id?.removePrefix(ALBUM_PREFIX) ?: return null
        return LocalCovers.imageFor(albumKey, track.id)
    }

    private fun LocalTrack.albumKey() = "$albumArtist\u0000$album"
    /** The library keeps the English stand-in, so that its ids do not depend on the language. */
    private fun artistName(name: String) = if (name == LocalLibrary.UNKNOWN_ARTIST) tr(name) else name
    private fun artistsOf(value: String) = value.split(';', '/').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(value) }

    /** Albums of [tracks] in library order, or newest first; covers are resolved only for the [limit] returned. */
    private fun albums(tracks: List<LocalTrack>, limit: Int = Int.MAX_VALUE, newestFirst: Boolean = false): List<Album> {
        val groups = tracks.groupBy { it.albumKey() }.entries.let { e ->
            if (newestFirst) e.sortedByDescending { g -> g.value.maxOf { it.modified } } else e
        }
        return groups.take(limit).map { (key, list) ->
            val first = list.first()
            Album(ALBUM_PREFIX + key, first.album, cover = first.cover(), artists = listOf(Artist(ARTIST_PREFIX + first.albumArtist, artistName(first.albumArtist))),
                trackCount = list.size.toLong(), duration = list.sumOf { it.durationMs ?: 0 }, isRadioSupported = true,
                extras = LOCAL_EXTRAS)
        }
    }

    private fun artists(tracks: List<LocalTrack>, limit: Int = Int.MAX_VALUE): List<Artist> {
        val firstTrack = LinkedHashMap<String, LocalTrack>()
        tracks.forEach { t -> artistsOf(t.artist).forEach { firstTrack.putIfAbsent(it, t) } }
        return firstTrack.entries.sortedBy { it.key.lowercase() }.take(limit)
            .map { (name, t) -> Artist(ARTIST_PREFIX + name, artistName(name), cover = t.cover(), isFollowable = false, isSaveable = false) }
    }

    /**
     * Home page laid out like the streaming services' (Deezer…): recently added albums as quick
     * tiles, then shelves of cover cards (latest tracks, albums to rediscover, all albums, artists).
     */
    override suspend fun loadHomeFeed(): Feed<Shelf> = withContext(Dispatchers.IO) {
        ensureScanned(false)
        val tracks = library.tracks
        // An empty library is a normal first-run state: the home page shows a hint instead of an error.
        if (tracks.isEmpty()) return@withContext emptyList<Shelf>().toFeed()
        val byDate = tracks.sortedByDescending { it.modified }
        val albumKeys = tracks.mapTo(LinkedHashSet()) { it.albumKey() }
        val shelves = buildList<Shelf> {
            add(Shelf.Lists.Items("recent-albums", tr("Recently added"), albums(tracks, 6, newestFirst = true),
                more = lazyFeed { albums(tracks, newestFirst = true).map { it.toShelf() } }))
            add(Shelf.Lists.Items("recent-tracks", tr("New tracks"), byDate.take(20).map { it.toTrack() },
                more = lazyFeed { byDate.take(500).map { it.toTrack().toShelf() } }))
            if (albumKeys.size > 12) {
                val picks = albumKeys.shuffled().take(15).toSet()
                add(Shelf.Lists.Items("rediscover", tr("Rediscover"), albums(tracks.filter { it.albumKey() in picks })))
            }
            add(Shelf.Lists.Items("albums", tr("Albums"), albums(tracks, 30), more = lazyFeed { albums(tracks).map { it.toShelf() } }))
            add(Shelf.Lists.Items("artists", tr("Artists"), artists(tracks, 30), more = lazyFeed { artists(tracks).map { it.toShelf() } }))
        }
        shelves.toFeed()
    }

    /** "See all" pages are built only when opened (covers of a large library cost a folder listing each). */
    private fun lazyFeed(build: () -> List<Shelf>): Feed<Shelf> = Feed(emptyList()) {
        Feed.Data(dev.brahmkshatriya.echo.common.helpers.PagedData.Single { withContext(Dispatchers.IO) { build() } })
    }

    override suspend fun loadLibraryFeed(): Feed<Shelf> {
        ensureScanned(false)
        val tabs = listOf(Tab("tracks", tr("Tracks")), Tab("albums", tr("Albums")), Tab("artists", tr("Artists")), Tab("playlists", tr("Playlists")))
        return Feed(tabs) { tab ->
            val tracks = library.tracks
            val shelves: List<Shelf> = when (tab?.id) {
                "albums" -> albums(tracks).map { it.toShelf() }
                "artists" -> artists(tracks).map { it.toShelf() }
                "playlists" -> playlists.all().map { it.toShelf() }
                else -> tracks.map { it.toTrack().toShelf() }
            }
            dev.brahmkshatriya.echo.common.helpers.PagedData.Single { shelves }.let { Feed.Data(it) }
        }
    }

    override suspend fun loadSearchFeed(query: String): Feed<Shelf> {
        ensureScanned(false)
        val q = query.trim().lowercase()
        if (q.isEmpty()) return withContext(Dispatchers.IO) { beforeSearch() }.toFeed()
        val matches = library.tracks.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
        return listOf<Shelf>(
            Shelf.Lists.Tracks("tracks", tr("Tracks"), matches.take(100).map { it.toTrack() }),
            Shelf.Lists.Items("albums", tr("Albums"), albums(matches).take(50)),
            Shelf.Lists.Items("artists", tr("Artists"), artists(matches).filter { it.name.lowercase().contains(q) }.take(50)),
        ).filter { (it as Shelf.Lists<*>).list.isNotEmpty() }.toFeed()
    }

    /** What the search page shows before anything is typed: the genres, then the artists. */
    private fun beforeSearch(): List<Shelf> {
        val tracks = library.tracks
        val genres = tracks.filter { !it.genre.isNullOrBlank() }.groupBy { it.genre!!.trim() }.entries.sortedByDescending { it.value.size }.take(GENRES_SHOWN)
            .map { (name, songs) -> Shelf.Category("genre:$name", name, lazyFeed { songs.map { it.toTrack().toShelf() } }) }
        return listOf<Shelf>(
            Shelf.Lists.Categories("genres", tr("Genres"), genres),
            Shelf.Lists.Items("artists", tr("Artists"), artists(tracks, 30), more = lazyFeed { artists(tracks).map { it.toShelf() } }),
        ).filter { (it as Shelf.Lists<*>).list.isNotEmpty() }
    }

    override suspend fun loadTrack(track: Track, isDownload: Boolean): Track {
        val local = library.tracks.find { it.path == track.id }
        if (local == null && !File(track.id).isFile) throw ClientException.NotSupported("File not found: ${track.title}")
        return local?.toTrack() ?: track
    }

    override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media {
        val file = File(streamable.id)
        if (!file.isFile) throw ClientException.NotSupported("File not found: ${file.name}")
        return file.toURI().toString().toServerMedia()
    }

    override suspend fun loadFeed(track: Track): Feed<Shelf>? = null

    override suspend fun loadAlbum(album: Album): Album = album
    override suspend fun loadTracks(album: Album): Feed<Track> =
        library.tracks.filter { ALBUM_PREFIX + it.albumKey() == album.id }.map { it.toTrack() }.toFeed()
    override suspend fun loadFeed(album: Album): Feed<Shelf>? = null

    override suspend fun loadArtist(artist: Artist): Artist = artist
    override suspend fun loadFeed(artist: Artist): Feed<Shelf> {
        val name = artist.id.removePrefix(ARTIST_PREFIX)
        val tracks = library.tracks.filter { artistsOf(it.artist).contains(name) || it.albumArtist == name }
        return listOf<Shelf>(
            Shelf.Lists.Tracks("tracks", tr("Tracks"), tracks.map { it.toTrack() }),
            Shelf.Lists.Items("albums", tr("Albums"), albums(tracks)),
        ).toFeed()
    }

    override suspend fun radio(item: EchoMediaItem, context: EchoMediaItem?): Radio =
        Radio("radio:" + item.id, "${item.title} radio", extras = mapOf("seed" to item.id, "artist" to ((item as? Track)?.artists?.firstOrNull()?.name ?: "")) +
            (if (item is Playlist) mapOf("playlist" to item.id) else emptyMap()))

    override suspend fun loadRadio(radio: Radio): Radio = radio

    override suspend fun loadTracks(radio: Radio): Feed<Track> {
        val artist = radio.extras["artist"].orEmpty()
        radio.extras["playlist"]?.let { id ->
            val own = playlistStore.find(id)?.tracks.orEmpty().map(::current)
            return (own + library.tracks.shuffled().take(25).map { it.toTrack() }).distinctBy { it.id }.shuffled().toFeed()
        }
        val seed = radio.extras["seed"]
        val pool = library.tracks.filter { it.path != seed }
        val sameArtist = pool.filter { artist.isNotEmpty() && it.artist.contains(artist) }.shuffled().take(10)
        val others = (pool - sameArtist.toSet()).shuffled().take(20 - sameArtist.size)
        return (sameArtist + others).shuffled().map { it.toTrack() }.toFeed()
    }

    // ---- Playlists and likes, kept by Echo: Windows has no equivalent of Android's MediaStore playlists ----

    private val playlists = LocalPlaylists(playlistStore, hasRadio = true, refresh = ::current)

    @Volatile private var byPath: Pair<List<LocalTrack>, Map<String, LocalTrack>> = emptyList<LocalTrack>() to emptyMap()
    private fun find(path: String): LocalTrack? {
        val tracks = library.tracks
        val index = byPath.takeIf { it.first === tracks } ?: (tracks to tracks.associateBy { it.path }).also { byPath = it }
        return index.second[path]
    }

    /**
     * Current tags and cover of a track of a playlist. A file missing from the library (deleted,
     * excluded folder, unplugged drive…) stays listed as it was when it was added.
     */
    fun current(track: Track): Track = find(track.id)?.toTrack() ?: track.copy(cover = coverOf(track) ?: track.cover)

    /**
     * Playlists and likes follow a file that was moved or renamed: the old path is gone and exactly
     * one file of the library has the same title, artist, album and duration.
     */
    private fun followMovedFiles() {
        val byTags by lazy { library.tracks.groupBy { listOf(it.title, it.artist, it.album, it.durationMs) } }
        fun moved(track: Track): Track? {
            if (find(track.id) != null || File(track.id).exists()) return null
            val key = listOf(track.title, track.extras[KEY_ARTIST_TAG], track.album?.title, track.duration)
            return byTags[key]?.singleOrNull()?.takeIf { it.durationMs != null }?.toTrack()
        }
        runCatching {
            playlistStore.replaceTracks(::moved)
            fun movedInUnified(track: Track) = if (track.extras[UnifiedExtension.KEY] == ID) moved(track)?.tag(ID) else null
            mixedPlaylistStore?.replaceTracks(::movedInUnified)
            savedItems?.replaceTracks(::movedInUnified)
        }.onFailure { log.warn("Cannot update the playlists after the scan", it) } // Tried again at the next scan.
    }

    override suspend fun loadPlaylist(playlist: Playlist): Playlist = playlists.load(playlist)
    override suspend fun loadTracks(playlist: Playlist): Feed<Track> {
        ensureScanned(false)
        return playlists.tracks(playlist).toFeed()
    }
    override suspend fun loadFeed(playlist: Playlist): Feed<Shelf>? = null

    override suspend fun listEditablePlaylists(track: Track?): List<Pair<Playlist, Boolean>> = playlists.editable(track)
    override suspend fun createPlaylist(title: String, description: String?): Playlist = playlists.create(title, description)
    override suspend fun deletePlaylist(playlist: Playlist) = playlists.delete(playlist)
    override suspend fun editPlaylistMetadata(playlist: Playlist, title: String, description: String?) = playlists.edit(playlist, title, description)
    override suspend fun editPlaylistCover(playlist: Playlist, cover: File?) = playlists.setCover(playlist, cover)
    override suspend fun addTracksToPlaylist(playlist: Playlist, tracks: List<Track>, index: Int, new: List<Track>) = playlists.add(playlist, index, new)
    override suspend fun removeTracksFromPlaylist(playlist: Playlist, tracks: List<Track>, indexes: List<Int>) = playlists.remove(playlist, tracks, indexes)
    override suspend fun moveTrackInPlaylist(playlist: Playlist, tracks: List<Track>, fromIndex: Int, toIndex: Int) =
        playlists.move(playlist, tracks, fromIndex, toIndex)

    override suspend fun likeItem(item: EchoMediaItem, shouldLike: Boolean) {
        if (item !is Track) throw ClientException.NotSupported(tr("Only tracks can be liked"))
        playlists.setLiked(item, shouldLike)
    }
    override suspend fun isItemLiked(item: EchoMediaItem): Boolean = item is Track && playlists.isLiked(item)

    companion object {
        private val log = LoggerFactory.getLogger(OfflineExtension::class.java)
        /** Artist tag as written in the file, to recognise a moved file. */
        private const val KEY_ARTIST_TAG = "artist_tag"
        const val ID = "offline"
        const val KEY_FOLDERS = "folders"
        private const val GENRES_SHOWN = 40
        private const val KEY_EXCLUDED = "excluded_keywords"
        private const val KEY_MIN_DURATION = "min_duration"
        private const val ARTIST_PREFIX = "artist:"
        private const val ALBUM_PREFIX = "album:"
        /** Extra set on every track and album of this extension: the files are on this computer. */
        const val KEY_LOCAL = "echo_local_file"
        private val LOCAL_EXTRAS = mapOf(KEY_LOCAL to "true")

        val metadata = Metadata(
            className = OfflineExtension::class.java.name,
            path = "",
            importType = ImportType.BuiltIn,
            type = ExtensionType.MUSIC,
            id = ID,
            name = "Offline",
            version = "1.0.0",
            description = "Music files on this computer",
            author = "Echo Desktop",
        )
    }
}
