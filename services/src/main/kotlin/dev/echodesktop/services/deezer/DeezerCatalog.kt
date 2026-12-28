package dev.echodesktop.services.deezer

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.Page
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeedData
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Tab
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.KSerializer
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory

/** Where the sound of a track comes from: the same recording on another service, or null when it is not surely there. */
fun interface SoundSource {
    suspend fun find(track: Track): Streamable.Media.Server?
}

/**
 * The public catalogue of Deezer: home, search, albums, artists, playlists and mixes. Deezer protects its own
 * streams, which stay with its installed extension: here the sound is the one of the same recording elsewhere.
 */
class DeezerCatalog(
    http: OkHttpClient,
    private val sound: SoundSource,
    /** Translates a text of the interface. */
    private val tr: (String) -> String = { it },
    server: HttpUrl = DeezerApi.SERVER,
) : HomeFeedClient, SearchFeedClient, TrackClient, AlbumClient, ArtistClient, PlaylistClient, RadioClient, ShareClient {
    private val log = LoggerFactory.getLogger(DeezerCatalog::class.java)
    private val api = DeezerApi(http, server)

    /** One kind of thing Deezer lists, and how it is shown. */
    private class Kind<T>(val name: String, val label: String, val type: KSerializer<T>, val item: (T) -> EchoMediaItem)

    private val tracks = Kind("track", "Tracks", DeezerTrack.serializer()) { it.toTrack() }
    private val albums = Kind("album", "Albums", DeezerAlbum.serializer()) { it.toAlbum() }
    private val artists = Kind("artist", "Artists", DeezerArtist.serializer()) { it.toArtist() }
    private val playlists = Kind("playlist", "Playlists", DeezerPlaylist.serializer()) { it.toPlaylist(tr(LOVED)) }
    private val kinds = listOf(tracks, albums, artists, playlists)

    private suspend fun <T> page(type: KSerializer<T>, path: String, index: Int, vararg query: Pair<String, String>): DeezerPage<T> =
        api.get(DeezerPage.serializer(type), path, *query, "index" to "$index", "limit" to "$PAGE")

    /** The pages of a list, asked for one after the other as they are shown. */
    private fun <T, R : Any> paged(type: KSerializer<T>, path: String, vararg query: Pair<String, String>, map: (T) -> R): PagedData<R> =
        PagedData.Continuous { key ->
            val index = key?.toIntOrNull() ?: 0
            val page = page(type, path, index, *query)
            Page(page.data.map(map), "${index + PAGE}".takeIf { page.next != null && page.data.isNotEmpty() })
        }

    private fun <T> shelves(kind: Kind<T>, path: String, vararg query: Pair<String, String>): Feed<Shelf> =
        Feed(emptyList()) { paged<T, Shelf>(kind.type, path, *query) { kind.item(it).toShelf() }.toFeedData() }

    private fun <T> shelf(kind: Kind<T>, id: String, title: String, found: List<T>, more: Feed<Shelf>?): Shelf? {
        val items = found.map(kind.item)
        return when {
            items.isEmpty() -> null
            items.all { it is Track } -> Shelf.Lists.Tracks(id, tr(title), items.filterIsInstance<Track>().take(TRACKS), more = more)
            else -> Shelf.Lists.Items(id, tr(title), items.take(SHELF), more = more)
        }
    }

    private suspend fun <T> shelf(kind: Kind<T>, id: String, title: String, path: String, vararg query: Pair<String, String>): Shelf? =
        shelf(kind, id, title, page(kind.type, path, 0, *query).data, shelves(kind, path, *query))

    /** Loads the shelves side by side. One that fails does not take the others with it, unless none is left. */
    private suspend fun together(loads: List<suspend () -> List<Shelf>>): List<Shelf> = coroutineScope {
        val results = loads.map { load ->
            async {
                try {
                    Result.success(load())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.warn("Deezer did not give a part of a page: {}", e.toString())
                    Result.failure(e)
                }
            }
        }.awaitAll()
        val shelves = results.flatMap { it.getOrNull().orEmpty() }
        if (shelves.isEmpty()) results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        shelves
    }

    // ---------------------------------------------------------------- home

    override suspend fun loadHomeFeed(): Feed<Shelf> = together(
        listOf(
            { chart(0) },
            { listOfNotNull(shelf(albums, "releases", "New releases", "editorial/0/releases")) },
            { listOfNotNull(genres()) },
        ),
    ).toFeed()

    private suspend fun chart(genre: Long): List<Shelf> {
        val chart = api.get(DeezerChart.serializer(), "chart/$genre", "limit" to "$SHELF")
        return listOfNotNull(
            shelf(tracks, "chart-tracks", "Most played tracks", chart.tracks.data, shelves(tracks, "chart/$genre/tracks")),
            shelf(playlists, "chart-playlists", "Popular playlists", chart.playlists.data, shelves(playlists, "chart/$genre/playlists")),
            shelf(albums, "chart-albums", "Popular albums", chart.albums.data, shelves(albums, "chart/$genre/albums")),
            shelf(artists, "chart-artists", "Popular artists", chart.artists.data, shelves(artists, "chart/$genre/artists")),
        )
    }

    private suspend fun genres(): Shelf? {
        val found = api.get(DeezerPage.serializer(DeezerGenre.serializer()), "genre").data.filter { it.id > 0 }.map { genre ->
            Shelf.Category("${genre.id}", genre.name, PagedData.Single { chart(genre.id) }.toFeed(), image = genre.picture?.toImageHolder())
        }
        return if (found.isEmpty()) null else Shelf.Lists.Categories("genres", tr("Genres"), found, type = Shelf.Lists.Type.Grid)
    }

    // -------------------------------------------------------------- search

    override suspend fun loadSearchFeed(query: String): Feed<Shelf> {
        val text = query.trim().take(MAX_QUERY)
        if (text.isEmpty()) return emptyList<Shelf>().toFeed()
        val tabs = listOf(Tab(TAB_ALL, tr("All"))) + kinds.map { Tab(it.name, tr(it.label)) }
        return Feed(tabs) { tab ->
            val kind = kinds.find { it.name == tab?.id }
            if (kind != null) results(kind, text)
            else PagedData.Single { together(kinds.map { suspend { listOfNotNull(overview(it, text)) } }) }.toFeedData()
        }
    }

    private fun <T> results(kind: Kind<T>, query: String): Feed.Data<Shelf> =
        paged<T, Shelf>(kind.type, "search/${kind.name}", "q" to query) { kind.item(it).toShelf() }.toFeedData()

    private suspend fun <T> overview(kind: Kind<T>, query: String) = shelf(kind, kind.name, kind.label, "search/${kind.name}", "q" to query)

    // ------------------------------------------------------------ playback

    override suspend fun loadTrack(track: Track, isDownload: Boolean): Track {
        // The lists already say what the sound is looked for with.
        val known = if (track.duration != null && track.artists.isNotEmpty()) track else {
            val found = api.get(DeezerTrack.serializer(), "track/${checked(track.id)}").toTrack()
            found.copy(cover = track.cover ?: found.cover, album = track.album ?: found.album)
        }
        val wanted = mapOf(EXTRA_TITLE to known.title, EXTRA_ARTISTS to known.artists.joinToString("\n") { it.name }, EXTRA_DURATION to "${known.duration ?: 0}")
        return known.copy(streamables = listOf(Streamable.server(known.id, 0, "YouTube Music", wanted)))
    }

    override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media {
        val wanted = Track(
            streamable.id, streamable.extras[EXTRA_TITLE].orEmpty(), duration = streamable.extras[EXTRA_DURATION]?.toLongOrNull()?.takeIf { it > 0 },
            artists = streamable.extras[EXTRA_ARTISTS].orEmpty().lines().filter { it.isNotBlank() }.map { Artist("", it) },
        )
        return sound.find(wanted) ?: throw ClientException.NotSupported(tr("This recording was not found on YouTube Music. The Deezer .eapk, once installed, plays it from Deezer."))
    }

    override suspend fun loadFeed(track: Track): Feed<Shelf>? = null

    // ------------------------------------------- albums, playlists, artists

    override suspend fun loadAlbum(album: Album): Album = api.get(DeezerAlbum.serializer(), "album/${checked(album.id)}").toAlbum()

    override suspend fun loadTracks(album: Album): Feed<Track> =
        paged(DeezerTrack.serializer(), "album/${checked(album.id)}/tracks") { it.toTrack(album) }.toFeed()

    override suspend fun loadFeed(album: Album): Feed<Shelf>? {
        val artist = album.artists.firstOrNull { ID.matches(it.id) } ?: return null
        return PagedData.Single { listOfNotNull(shelf(albums, "albums", "Albums", "artist/${artist.id}/albums")) }.toFeed()
    }

    override suspend fun loadPlaylist(playlist: Playlist): Playlist =
        api.get(DeezerPlaylist.serializer(), "playlist/${checked(playlist.id)}").toPlaylist(tr(LOVED))

    override suspend fun loadTracks(playlist: Playlist): Feed<Track> =
        paged(DeezerTrack.serializer(), "playlist/${checked(playlist.id)}/tracks") { it.toTrack() }.toFeed()

    override suspend fun loadFeed(playlist: Playlist): Feed<Shelf>? = null

    override suspend fun loadArtist(artist: Artist): Artist = api.get(DeezerArtist.serializer(), "artist/${checked(artist.id)}").toArtist()

    override suspend fun loadFeed(artist: Artist): Feed<Shelf> {
        val path = "artist/${checked(artist.id)}"
        return together(
            listOf(
                { listOfNotNull(shelf(tracks, "top", "Tracks", "$path/top")) },
                { listOfNotNull(shelf(albums, "albums", "Albums", "$path/albums")) },
                { listOfNotNull(shelf(playlists, "playlists", "Playlists", "$path/playlists")) },
                { listOfNotNull(shelf(artists, "related", "Similar artists", "$path/related")) },
            ),
        ).toFeed()
    }

    // ---------------------------------------------------------- mixes, links

    override suspend fun radio(item: EchoMediaItem, context: EchoMediaItem?): Radio {
        val artist = when (item) {
            is Radio -> return item
            is Artist -> item
            is Track -> item.artists.firstOrNull()
            is Album -> item.artists.firstOrNull()
            is Playlist -> page(DeezerTrack.serializer(), "playlist/${checked(item.id)}/tracks", 0).data.randomOrNull()?.artist?.toArtist()
        }?.takeIf { ID.matches(it.id) } ?: throw ClientException.NotSupported(tr("Deezer has no mix for this"))
        return Radio(artist.id, item.title, cover = item.cover ?: artist.cover)
    }

    override suspend fun loadRadio(radio: Radio): Radio = radio

    override suspend fun loadTracks(radio: Radio): Feed<Track> =
        PagedData.Single { page(DeezerTrack.serializer(), "artist/${checked(radio.id)}/radio", 0).data.map { it.toTrack() } }.toFeed()

    override suspend fun onShare(item: EchoMediaItem): String {
        val kind = when (item) { is Track -> "track"; is Album -> "album"; is Playlist -> "playlist"; is Artist, is Radio -> "artist" }
        return "https://www.deezer.com/$kind/${checked(item.id)}"
    }

    // -------------------------------------------------------- public profile

    /** What the owner of a [profile] shows to everyone: the favourite tracks and the playlists, the albums and the artists. */
    suspend fun library(profile: String): List<Shelf> = together(
        listOf(
            { listOfNotNull(shelf(playlists, "profile-playlists", "Playlists", "user/${checked(profile)}/playlists")) },
            { listOfNotNull(shelf(albums, "profile-albums", "Albums", "user/${checked(profile)}/albums")) },
            { listOfNotNull(shelf(artists, "profile-artists", "Artists", "user/${checked(profile)}/artists")) },
        ),
    )

    /** Ids also come from links and saved files: only what Deezer itself uses goes in an address. */
    private fun checked(id: String): String = id.takeIf(ID::matches) ?: throw ClientException.NotSupported(tr("Invalid Deezer address"))

    companion object {
        private const val TAB_ALL = "all"
        private const val LOVED = "Favourite tracks on Deezer"
        private const val PAGE = 50
        private const val SHELF = 20
        private const val TRACKS = 10
        private const val MAX_QUERY = 200
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ARTISTS = "artists"
        private const val EXTRA_DURATION = "duration"
        private val ID = Regex("[0-9]{1,18}")
        private val PROFILE = Regex("(?:/profile/|/user/|^)([0-9]{1,18})(?:[/?#].*)?$")

        /** The number of a profile, alone or in its address: https://www.deezer.com/fr/profile/123. */
        fun profileId(text: String): String? = PROFILE.find(text.trim())?.groupValues?.get(1)
    }
}
