package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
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
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Media.Companion.toServerMedia
import dev.brahmkshatriya.echo.common.models.Tab
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.SettingSlider
import dev.brahmkshatriya.echo.common.settings.SettingTextInput
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.playback.mix.MixCandidate
import dev.echodesktop.core.playback.mix.MixQuery
import dev.echodesktop.core.playback.mix.MixSource
import dev.echodesktop.core.playback.mix.TrackFeatures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Built-in extension for music files on this computer (desktop equivalent of Echo's
 * MediaStore-based "Offline" extension).
 */
class OfflineExtension(private val library: LocalLibrary, private val defaultFolder: File) :
    ExtensionClient, HomeFeedClient, SearchFeedClient, LibraryFeedClient, TrackClient, AlbumClient, ArtistClient, RadioClient {

    private lateinit var settings: Settings
    @Volatile private var scanned = false

    override suspend fun getSettingItems(): List<Setting> = listOf(
        SettingTextInput("Music folders", KEY_FOLDERS, "Folders to scan, separated by ';'", defaultFolder.absolutePath),
        SettingTextInput("Excluded folder keywords", KEY_EXCLUDED, "Folders whose name contains one of these words (separated by ';') are ignored", ""),
        SettingSlider("Minimum duration (seconds)", KEY_MIN_DURATION, "Shorter files are hidden", 10, 0, 120, 12),
    )

    override fun setSettings(settings: Settings) {
        this.settings = settings
    }

    override suspend fun onExtensionSelected() = ensureScanned(force = false)

    suspend fun ensureScanned(force: Boolean) = withContext(Dispatchers.IO) {
        if (scanned && !force) return@withContext
        val folders = (settings.getString(KEY_FOLDERS) ?: defaultFolder.absolutePath)
            .split(';').map { it.trim() }.filter { it.isNotEmpty() }.map(::File)
        val excluded = settings.getString(KEY_EXCLUDED).orEmpty().split(';').map { it.trim() }
        val min = (settings.getInt(KEY_MIN_DURATION) ?: 10) * 1000L
        library.scan(folders, excluded, min)
        scanned = true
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
        artists = artistsOf(artist).map { Artist(ARTIST_PREFIX + it, it) },
        album = Album(ALBUM_PREFIX + albumKey(), album, artists = listOf(Artist(ARTIST_PREFIX + albumArtist, albumArtist))),
        duration = durationMs,
        genres = listOfNotNull(genre),
        albumOrderNumber = trackNumber,
        albumDiscNumber = discNumber,
        streamables = listOf(Streamable.server(path, 0, path.substringAfterLast('.').uppercase())),
        isLikeable = false, isHideable = false, isShareable = false, isSaveable = false,
    )

    private fun LocalTrack.albumKey() = "$albumArtist\u0000$album"
    private fun artistsOf(value: String) = value.split(';', '/').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(value) }

    private fun albums(tracks: List<LocalTrack>) = tracks.groupBy { it.albumKey() }.map { (key, list) ->
        val first = list.first()
        Album(ALBUM_PREFIX + key, first.album, artists = listOf(Artist(ARTIST_PREFIX + first.albumArtist, first.albumArtist)),
            trackCount = list.size.toLong(), duration = list.sumOf { it.durationMs ?: 0 }, isRadioSupported = true)
    }

    private fun artists(tracks: List<LocalTrack>) = tracks.flatMap { artistsOf(it.artist) }.distinct().sortedBy { it.lowercase() }
        .map { Artist(ARTIST_PREFIX + it, it, isFollowable = false, isSaveable = false) }

    override suspend fun loadHomeFeed(): Feed<Shelf> {
        ensureScanned(false)
        val tracks = library.tracks
        // An empty library is a normal first-run state: the home page shows a hint instead of an error.
        if (tracks.isEmpty()) return emptyList<Shelf>().toFeed()
        val recent = tracks.sortedByDescending { it.modified }.take(30).map { it.toTrack() }
        return listOf<Shelf>(
            Shelf.Lists.Tracks("recent", "Recently added", recent),
            Shelf.Lists.Items("albums", "Albums", albums(tracks).take(30), more = albums(tracks).map { it.toShelf() }.toFeed()),
            Shelf.Lists.Items("artists", "Artists", artists(tracks).take(30), more = artists(tracks).map { it.toShelf() }.toFeed()),
        ).toFeed()
    }

    override suspend fun loadLibraryFeed(): Feed<Shelf> {
        ensureScanned(false)
        val tabs = listOf(Tab("tracks", "Tracks"), Tab("albums", "Albums"), Tab("artists", "Artists"))
        return Feed(tabs) { tab ->
            val tracks = library.tracks
            val shelves: List<Shelf> = when (tab?.id) {
                "albums" -> albums(tracks).map { it.toShelf() }
                "artists" -> artists(tracks).map { it.toShelf() }
                else -> tracks.map { it.toTrack().toShelf() }
            }
            dev.brahmkshatriya.echo.common.helpers.PagedData.Single { shelves }.let { Feed.Data(it) }
        }
    }

    override suspend fun loadSearchFeed(query: String): Feed<Shelf> {
        ensureScanned(false)
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList<Shelf>().toFeed()
        val matches = library.tracks.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
        return listOf<Shelf>(
            Shelf.Lists.Tracks("tracks", "Tracks", matches.take(100).map { it.toTrack() }),
            Shelf.Lists.Items("albums", "Albums", albums(matches).take(50)),
            Shelf.Lists.Items("artists", "Artists", artists(matches).filter { it.name.lowercase().contains(q) }.take(50)),
        ).filter { (it as Shelf.Lists<*>).list.isNotEmpty() }.toFeed()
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
            Shelf.Lists.Tracks("tracks", "Tracks", tracks.map { it.toTrack() }),
            Shelf.Lists.Items("albums", "Albums", albums(tracks)),
        ).toFeed()
    }

    override suspend fun radio(item: EchoMediaItem, context: EchoMediaItem?): Radio =
        Radio("radio:" + item.id, "${item.title} radio", extras = mapOf("seed" to item.id, "artist" to ((item as? Track)?.artists?.firstOrNull()?.name ?: "")))

    override suspend fun loadRadio(radio: Radio): Radio = radio

    override suspend fun loadTracks(radio: Radio): Feed<Track> {
        val artist = radio.extras["artist"].orEmpty()
        val seed = radio.extras["seed"]
        val pool = library.tracks.filter { it.path != seed }
        val sameArtist = pool.filter { artist.isNotEmpty() && it.artist.contains(artist) }.shuffled().take(10)
        val others = (pool - sameArtist.toSet()).shuffled().take(20 - sameArtist.size)
        return (sameArtist + others).shuffled().map { it.toTrack() }.toFeed()
    }

    companion object {
        const val ID = "offline"
        private const val KEY_FOLDERS = "folders"
        private const val KEY_EXCLUDED = "excluded_keywords"
        private const val KEY_MIN_DURATION = "min_duration"
        private const val ARTIST_PREFIX = "artist:"
        private const val ALBUM_PREFIX = "album:"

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
