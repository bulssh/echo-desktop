package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.QuickSearchClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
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
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.QuickSearchItem
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Tab
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.slf4j.LoggerFactory
import java.io.IOException
import kotlin.math.abs

/** YouTube Music as a source of Echo: home, search, artists, albums, playlists, mixes and playback. */
class YoutubeMusic(
    private val catalog: YoutubeCatalog,
    /** Translates a text of the interface. */
    private val tr: (String) -> String = { it },
    /** Tracks the listener likes, the latest first: the home page offers mixes made from them. */
    private val liked: suspend () -> List<Track> = { emptyList() },
) : HomeFeedClient, QuickSearchClient, TrackClient, AlbumClient, ArtistClient, PlaylistClient, RadioClient, ShareClient {
    private val log = LoggerFactory.getLogger(YoutubeMusic::class.java)

    private suspend fun <T> ask(block: YoutubeCatalog.() -> T): T = try {
        runInterruptible(Dispatchers.IO) { catalog.block() }
    } catch (e: ReCaptchaException) {
        throw IOException(tr("YouTube refuses this internet connection for now. Try again later."), e)
    } catch (e: SignInConfirmNotBotException) {
        throw IOException(tr("YouTube refuses this internet connection for now. Try again later."), e)
    }

    /** The pages of a list, asked for one after the other as they are shown. */
    private fun <T, R : Any> paged(first: YoutubeCatalog.() -> CatalogPage<T>, map: (T) -> R): PagedData<R> {
        val following = java.util.concurrent.ConcurrentHashMap<String, () -> CatalogPage<T>>()
        return PagedData.Continuous { key ->
            val page = ask { if (key == null) first() else checkNotNull(following[key]).invoke() }
            val number = ((key?.toIntOrNull() ?: 0) + 1).toString()
            page.next?.let { following[number] = it }
            Page(page.items.map(map), number.takeIf { page.next != null })
        }
    }

    private fun shelves(first: YoutubeCatalog.() -> CatalogPage<EchoMediaItem>): Feed.Data<Shelf> =
        paged<EchoMediaItem, Shelf>(first) { it.toShelf() }.toFeedData()

    /** A shelf that YouTube refuses must not take the others with it. */
    private suspend fun shelfOrNull(name: String, load: suspend () -> Shelf?): Shelf? = try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("YouTube did not give {}: {}", name, e.toString())
        null
    }

    // ---------------------------------------------------------------- home

    override suspend fun loadHomeFeed(): Feed<Shelf> = coroutineScope {
        val seeds = liked().distinctBy { it.artists.firstOrNull()?.name ?: it.id }.take(MIXES)
        val mixes = seeds.map { Radio(NewPipeCatalog.SONG_MIX + it.id, it.title, cover = it.cover, authors = it.artists) }
        val playlists = async {
            shelfOrNull("popular playlists") {
                val found = ask { search(POPULAR, SearchKind.Playlists) }.items
                if (found.isEmpty()) null
                else Shelf.Lists.Items("playlists", tr("Popular playlists"), found.take(SHELF), more = Feed(emptyList()) { shelves { search(POPULAR, SearchKind.Playlists) } })
            }
        }
        var failure: Exception? = null
        val trending = try {
            ask { trending() }.items
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("YouTube did not give the trending music: {}", e.toString())
            failure = e
            emptyList()
        }
        val shelves = listOfNotNull(
            mixes.takeIf { it.isNotEmpty() }?.let { Shelf.Lists.Items("mixes", tr("Mixes from your likes"), it) },
            trending.takeIf { it.isNotEmpty() }?.let {
                Shelf.Lists.Items("trending", tr("Trending music"), it.take(SHELF), more = it.map { t -> t.toShelf() }.toFeed())
            },
            playlists.await(),
        )
        // Nothing at all to show: the reason is worth more than an empty page.
        if (shelves.isEmpty()) failure?.let { throw it }
        shelves.toFeed()
    }

    // -------------------------------------------------------------- search

    override suspend fun quickSearch(query: String): List<QuickSearchItem> =
        if (query.isBlank()) emptyList() else ask { suggestions(query.trim()) }.map { QuickSearchItem.Query(it, false) }

    override suspend fun deleteQuickSearch(item: QuickSearchItem) = Unit // The history is kept by the application.

    override suspend fun loadSearchFeed(query: String): Feed<Shelf> {
        val text = query.trim().take(MAX_QUERY)
        if (text.isEmpty()) return emptyList<Shelf>().toFeed()
        val tabs = listOf(Tab(TAB_ALL, tr("All"))) + SearchKind.entries.map { Tab(it.name, tr(label(it))) }
        return Feed(tabs) { tab ->
            val kind = SearchKind.entries.find { it.name == tab?.id }
            if (kind != null) shelves { search(text, kind) } else PagedData.Single { overview(text) }.toFeedData()
        }
    }

    private suspend fun overview(query: String): List<Shelf> {
        var failure: Exception? = null
        val shelves = coroutineScope {
            SearchKind.entries.map { kind ->
                async {
                    shelfOrNull("$kind for a search") {
                        val found = try {
                            ask { search(query, kind) }.items
                        } catch (e: Exception) {
                            failure = e
                            throw e
                        }
                        val more = Feed<Shelf>(emptyList()) { shelves { search(query, kind) } }
                        when {
                            found.isEmpty() -> null
                            kind == SearchKind.Songs ->
                                Shelf.Lists.Tracks(kind.name, tr(label(kind)), found.filterIsInstance<Track>().take(SONGS_IN_OVERVIEW), more = more)
                            else -> Shelf.Lists.Items(kind.name, tr(label(kind)), found.take(SHELF), more = more)
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (shelves.isEmpty()) failure?.let { throw it }
        return shelves
    }

    private fun label(kind: SearchKind) = when (kind) {
        SearchKind.Songs -> "Tracks"
        SearchKind.Albums -> "Albums"
        SearchKind.Artists -> "Artists"
        SearchKind.Playlists -> "Playlists"
        SearchKind.Videos -> "Videos"
    }

    // ------------------------------------------------------------ playback

    override suspend fun loadTrack(track: Track, isDownload: Boolean): Track {
        val page = ask { stream(checked(track.id, VIDEO_ID)) }
        if (page.audio.isEmpty()) throw ClientException.NotSupported(tr("YouTube gives no sound for this track"))
        remember(track.id, page.audio)
        val found = page.track
        return track.copy(
            // The names of the list are tidier than those of the video ("Name - Topic", "Official Video"…).
            title = track.title.ifBlank { found.title },
            artists = track.artists.ifEmpty { found.artists },
            cover = track.cover ?: found.cover,
            duration = found.duration,
            plays = track.plays ?: found.plays,
            description = found.description,
            streamables = listOf(Streamable.server(track.id, page.audio.maxOf { it.quality }, "YouTube")),
        )
    }

    override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media {
        val id = checked(streamable.id, VIDEO_ID)
        val sources = remembered(id) ?: ask { stream(id) }.audio.also { remember(id, it) }
        if (sources.isEmpty()) throw ClientException.NotSupported(tr("YouTube gives no sound for this track"))
        return Streamable.Media.Server(sources, merged = false)
    }

    /** The sound of [track], known from another service; null when YouTube Music does not surely have this recording. */
    suspend fun soundOf(track: Track): Streamable.Media.Server? {
        val id = matches[track.id] ?: run {
            val query = "${track.title} ${track.artists.take(2).joinToString(" ") { it.name }}".take(MAX_QUERY)
            val songs = ask { search(query, SearchKind.Songs) }.items.filterIsInstance<Track>().filter { SameRecording.check(track, it) }
            val found = songs.minByOrNull { abs((it.duration ?: 0) - (track.duration ?: 0)) } ?: return null
            if (matches.size > MAX_MATCHES) matches.clear()
            found.id.also { matches[track.id] = it }
        }
        return loadStreamableMedia(Streamable.server(id, 0), false) as Streamable.Media.Server
    }

    /** Tracks of other services already found here. */
    private val matches = java.util.concurrent.ConcurrentHashMap<String, String>()

    private class Remembered(val sources: List<Streamable.Source.Http>, val at: Long)
    private val streams = java.util.concurrent.ConcurrentHashMap<String, Remembered>()

    /** The addresses found with a track serve right after, to play it: asking twice would double the wait. */
    private fun remember(id: String, sources: List<Streamable.Source.Http>) {
        if (streams.size > MAX_REMEMBERED) streams.clear()
        streams[id] = Remembered(sources, System.nanoTime())
    }

    private fun remembered(id: String) = streams.remove(id)?.takeIf { System.nanoTime() - it.at < FRESH_NANOS }?.sources

    override suspend fun loadFeed(track: Track): Feed<Shelf>? = null

    // ------------------------------------------- albums, playlists, artists

    override suspend fun loadAlbum(album: Album): Album {
        val page = ask { list(checked(album.id, LIST_ID)) }
        return album.copy(
            title = page.title.removePrefix(ALBUM_PREFIX), cover = album.cover ?: NewPipeCatalog.image(page.cover),
            artists = album.artists.ifEmpty { listOfNotNull(page.author?.let { Artist("", NewPipeCatalog.artistName(it)) }) },
            trackCount = page.trackCount ?: album.trackCount, description = page.description ?: album.description,
        )
    }

    override suspend fun loadTracks(album: Album): Feed<Track> {
        val id = checked(album.id, LIST_ID)
        var number = 0L
        // The videos of an album carry wide pictures: its cover is the right one.
        return paged({ list(id).tracks }) { it.copy(cover = album.cover ?: it.cover, album = album, albumOrderNumber = ++number) }.toFeed()
    }

    override suspend fun loadFeed(album: Album): Feed<Shelf>? = null

    override suspend fun loadPlaylist(playlist: Playlist): Playlist {
        val page = ask { list(checked(playlist.id, LIST_ID)) }
        return playlist.copy(
            title = page.title, cover = playlist.cover ?: NewPipeCatalog.image(page.cover), description = page.description ?: playlist.description,
            authors = playlist.authors.ifEmpty { listOfNotNull(page.author?.let { Artist("", it) }) }, trackCount = page.trackCount ?: playlist.trackCount,
        )
    }

    override suspend fun loadTracks(playlist: Playlist): Feed<Track> {
        val id = checked(playlist.id, LIST_ID)
        return paged({ list(id).tracks }) { it }.toFeed()
    }

    override suspend fun loadFeed(playlist: Playlist): Feed<Shelf>? = null

    override suspend fun loadArtist(artist: Artist): Artist {
        val page = ask { artist(checkedArtist(artist)) }
        return artist.copy(
            name = page.name, cover = NewPipeCatalog.image(page.cover) ?: artist.cover, bio = page.description,
            banners = listOfNotNull(NewPipeCatalog.image(page.banner)), isFollowable = false,
        )
    }

    override suspend fun loadFeed(artist: Artist): Feed<Shelf> {
        val page = ask { artist(checkedArtist(artist)) }
        val sections = coroutineScope {
            page.sections.map { section ->
                async {
                    shelfOrNull("the ${section.id} of an artist") {
                        val items = ask { section.load() }.items
                        val more = Feed<Shelf>(emptyList()) { shelves { section.load() } }
                        if (items.isEmpty()) null else Shelf.Lists.Items(section.id, tr(section.id.replaceFirstChar { it.uppercase() }), items.take(SHELF), more = more)
                    }
                }
            }.awaitAll().filterNotNull()
        }
        // The channel shows videos first; the songs under the artist's name are what a listener comes for.
        val songs = shelfOrNull("the songs of an artist") {
            val found = ask { search(page.name, SearchKind.Songs) }.items.filterIsInstance<Track>()
                .filter { t -> t.artists.any { it.id == artist.id || it.name.equals(page.name, ignoreCase = true) } }
            if (found.isEmpty()) null else Shelf.Lists.Tracks("songs", tr("Tracks"), found.take(SONGS_OF_ARTIST))
        }
        // Many channels list no album although YouTube Music has them.
        val albums = if (sections.any { it.id == "albums" }) null else shelfOrNull("the albums of an artist") {
            val found = ask { search(page.name, SearchKind.Albums) }.items.filterIsInstance<Album>()
                .filter { a -> a.artists.any { it.id == artist.id || it.name.equals(page.name, ignoreCase = true) } }
            if (found.isEmpty()) null else Shelf.Lists.Items("albums", tr("Albums"), found.take(SHELF))
        }
        return (listOfNotNull(songs, albums) + sections).toFeed()
    }

    // ---------------------------------------------------------------- mixes

    override suspend fun loadRadio(radio: Radio): Radio = radio

    override suspend fun loadTracks(radio: Radio): Feed<Track> {
        val id = checked(radio.id, LIST_ID)
        // A mix never ends: a bounded part is loaded, which the queue asks for in one go.
        return PagedData.Single {
            val tracks = LinkedHashMap<String, Track>()
            var page: CatalogPage<Track>? = ask { list(id) }.tracks
            var pages = 0
            while (page != null && pages < MIX_PAGES && tracks.size < MIX_TRACKS) {
                page.items.forEach { tracks.putIfAbsent(it.id, it) }
                val next = page.next
                page = if (next == null) null else ask { next() }
                pages++
            }
            tracks.values.toList()
        }.toFeed()
    }

    override suspend fun radio(item: EchoMediaItem, context: EchoMediaItem?): Radio {
        val seed = when (item) {
            is Track -> item
            is Album -> ask { list(checked(item.id, LIST_ID)) }.tracks.items.firstOrNull()
            is Playlist -> ask { list(checked(item.id, LIST_ID)) }.tracks.items.randomOrNull()
            is Artist -> ask { search(item.name, SearchKind.Songs) }.items.firstOrNull() as? Track
            is Radio -> return item
        } ?: throw ClientException.NotSupported(tr("YouTube has no mix for this"))
        return Radio(NewPipeCatalog.SONG_MIX + checked(seed.id, VIDEO_ID), item.title, cover = item.cover ?: seed.cover)
    }

    override suspend fun onShare(item: EchoMediaItem): String = when (item) {
        is Track -> NewPipeCatalog.videoUrl(item.id)
        is Artist -> NewPipeCatalog.channelUrl(checkedArtist(item))
        is Album, is Playlist, is Radio -> NewPipeCatalog.playlistUrl(item.id)
    }

    /** Ids also come from links and saved files: only what YouTube itself uses goes in an address. */
    private fun checked(id: String, pattern: Regex): String =
        id.takeIf(pattern::matches) ?: throw ClientException.NotSupported(tr("Invalid YouTube address"))

    /** Some names come without their channel. */
    private fun checkedArtist(artist: Artist): String = artist.id.takeIf(CHANNEL_ID::matches)
        ?: throw ClientException.NotSupported(tr("This artist has no page on YouTube"))

    companion object {
        private const val TAB_ALL = "all"
        private const val ALBUM_PREFIX = "Album - "
        private const val SHELF = 20
        private const val SONGS_IN_OVERVIEW = 5
        private const val SONGS_OF_ARTIST = 10
        private const val POPULAR = "top hits"
        private const val MIXES = 8
        private const val MIX_PAGES = 4
        private const val MIX_TRACKS = 60
        private const val MAX_QUERY = 200
        private const val MAX_REMEMBERED = 50
        private const val MAX_MATCHES = 5_000
        private const val FRESH_NANOS = 60L * 60 * 1_000_000_000
        private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        private val LIST_ID = Regex("[A-Za-z0-9_-]{10,100}")
        private val CHANNEL_ID = Regex("UC[A-Za-z0-9_-]{22}")
    }
}
