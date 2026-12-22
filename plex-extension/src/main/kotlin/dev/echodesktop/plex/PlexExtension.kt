package dev.echodesktop.plex

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.LoginClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.clients.TrackerMarkClient
import dev.brahmkshatriya.echo.common.helpers.ClientException
import dev.brahmkshatriya.echo.common.helpers.Page
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeedData
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Media.Companion.toMedia
import dev.brahmkshatriya.echo.common.models.Tab
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.models.TrackDetails
import dev.brahmkshatriya.echo.common.models.User
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import java.util.UUID

/**
 * Echo extension for the music libraries of a Plex Media Server.
 *
 * Works like the Jellyfin extension: sign in once, then browse, search and play the
 * server's music. Files are played as they are stored on the server (direct play).
 */
class PlexExtension(private val plexTv: String = PlexAuth.PLEX_TV) :
    ExtensionClient,
    LoginClient.CustomInput,
    HomeFeedClient,
    LibraryFeedClient,
    SearchFeedClient,
    AlbumClient,
    ArtistClient,
    PlaylistClient,
    TrackClient,
    LikeClient,
    TrackerMarkClient {

    private var settings: Settings? = null
    private val http = PlexHttp({ clientId() })
    private val auth by lazy { PlexAuth(http, plexTv) }

    @Volatile private var user: User? = null
    @Volatile private var server: PlexServer? = null

    // ----------------------------------------------------------------- settings

    override suspend fun getSettingItems(): List<Setting> = emptyList()

    override fun setSettings(settings: Settings) {
        this.settings = settings
    }

    /** Random identifier of this installation, required by Plex (not personal data). */
    private fun clientId(): String {
        val store = settings ?: return FALLBACK_CLIENT_ID
        return store.getString(KEY_CLIENT_ID)?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().also { store.putString(KEY_CLIENT_ID, it) }
    }

    // -------------------------------------------------------------------- login

    override val forms: List<LoginClient.Form>
        get() = listOf(
            LoginClient.Form(
                key = FORM_ACCOUNT,
                label = t("Plex account", "Compte Plex"),
                icon = LoginClient.InputField.Type.Email,
                inputFields = listOf(
                    LoginClient.InputField(LoginClient.InputField.Type.Email, "login", t("Email or username", "E-mail ou nom d'utilisateur"), true),
                    LoginClient.InputField(LoginClient.InputField.Type.Password, "password", t("Password", "Mot de passe"), true),
                    LoginClient.InputField(
                        LoginClient.InputField.Type.Number, "code", t("Two-step verification code (if enabled)", "Code de validation en deux étapes (si activée)"), false,
                        Regex("^\\d{0,8}$"),
                    ),
                ),
            ),
            LoginClient.Form(
                key = FORM_SERVER,
                label = t("Server address and token", "Adresse du serveur et jeton"),
                icon = LoginClient.InputField.Type.Url,
                inputFields = listOf(
                    LoginClient.InputField(LoginClient.InputField.Type.Url, "address", t("Address (e.g. http://192.168.1.10:32400)", "Adresse (ex. http://192.168.1.10:32400)"), true),
                    LoginClient.InputField(LoginClient.InputField.Type.Password, "token", t("X-Plex-Token", "Jeton X-Plex-Token"), true),
                ),
            ),
        )

    override suspend fun onLogin(key: String, data: Map<String, String?>): List<User> = when (key) {
        FORM_ACCOUNT -> auth.signInWithAccount(data["login"].orEmpty(), data["password"].orEmpty(), data["code"])
        FORM_SERVER -> auth.signInWithServer(data["address"].orEmpty(), data["token"].orEmpty())
        else -> throw ClientException.NotSupported("login form $key")
    }

    override fun setLoginUser(user: User?) {
        this.user = user
        server = user?.let { PlexAuth.server(http, it) }
    }

    override suspend fun getCurrentUser(): User? = user

    private fun server(): PlexServer = server ?: throw ClientException.LoginRequired()

    private suspend fun mapper(server: PlexServer) = PlexMapper(server.baseUrl(), server.authHeaders)

    // -------------------------------------------------------------- data helpers

    /** Pages of `Metadata` from [path], mapped with [map] (items that fail to map are skipped). */
    private fun <T : Any> paged(
        path: String,
        params: Map<String, String?> = emptyMap(),
        map: (PlexMapper, JSONObject) -> T?,
    ): PagedData<T> = PagedData.Continuous { continuation ->
        val server = server()
        val start = continuation?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val container = server.get(path, params + mapOf(START to start.toString(), SIZE to PAGE_SIZE.toString()))
        val mapper = mapper(server)
        val raw = container.array("Metadata").objects()
        val items = raw.mapNotNull { runCatching { map(mapper, it) }.getOrNull() }
        val total = container.long("totalSize")
        val next = start + raw.size
        Page(items, if (raw.size >= PAGE_SIZE && (total == null || next < total)) next.toString() else null)
    }

    /** First [limit] items of [path]. */
    private suspend fun <T : Any> first(
        path: String,
        params: Map<String, String?> = emptyMap(),
        limit: Int = SHELF_SIZE,
        map: (PlexMapper, JSONObject) -> T?,
    ): List<T> {
        val server = server()
        val container = server.get(path, params + mapOf(START to "0", SIZE to limit.toString()))
        val mapper = mapper(server)
        return container.array("Metadata").objects().mapNotNull { runCatching { map(mapper, it) }.getOrNull() }
    }

    /** The same listing over every music library of the server. */
    @Suppress("SpreadOperator") // PagedData.Concat only takes varargs; a handful of sections.
    private fun <T : Any> overSections(
        params: Map<String, String?>,
        map: (PlexMapper, JSONObject) -> T?,
    ): PagedData<T> = PagedData.Suspend {
        val sections = server().musicSections()
        when (sections.size) {
            0 -> PagedData.empty()
            1 -> paged("/library/sections/${sections[0].key}/all", params, map)
            else -> PagedData.Concat(*sections.map { paged("/library/sections/${it.key}/all", params, map) }.toTypedArray())
        }
    }

    private fun mediaItem(mapper: PlexMapper, json: JSONObject): Shelf? = mapper.item(json)?.let { Shelf.Item(it) }

    private fun moreFeed(data: PagedData<Shelf>): Feed<Shelf> = data.toFeed()

    // --------------------------------------------------------------------- feeds

    override suspend fun loadHomeFeed(): Feed<Shelf> {
        val shelves = coroutineScope {
            val sections = server().musicSections()
            val multiple = sections.size > 1
            val perSection = sections.map { section ->
                async {
                    val suffix = if (multiple) " · ${section.title}" else ""
                    val path = "/library/sections/${section.key}/all"
                    val recent = mapOf(TYPE to TYPE_ALBUM, SORT to "addedAt:desc")
                    val played = mapOf(TYPE to TYPE_ALBUM, SORT to "lastViewedAt:desc", "lastViewedAt>>" to "0")
                    val top = mapOf(TYPE to TYPE_TRACK, SORT to "viewCount:desc", "viewCount>>" to "0")
                    listOfNotNull(
                        first(path, recent) { m, j -> m.item(j) }.takeIf { it.isNotEmpty() }?.let {
                            Shelf.Lists.Items("recent-${section.key}", t("Recently added", "Ajoutés récemment") + suffix, it,
                                more = moreFeed(paged(path, recent, ::mediaItem)))
                        },
                        first(path, played) { m, j -> m.item(j) }.takeIf { it.isNotEmpty() }?.let {
                            Shelf.Lists.Items("played-${section.key}", t("Recently played", "Écoutés récemment") + suffix, it,
                                more = moreFeed(paged(path, played, ::mediaItem)))
                        },
                        first(path, top) { m, j -> m.track(j) }.takeIf { it.isNotEmpty() }?.let {
                            Shelf.Lists.Tracks("top-${section.key}", t("Most played", "Les plus écoutés") + suffix, it,
                                more = moreFeed(paged(path, top, ::mediaItem)))
                        },
                    )
                }
            }
            val playlists = async {
                first("/playlists", PLAYLISTS) { m, j -> m.item(j) }.takeIf { it.isNotEmpty() }?.let {
                    Shelf.Lists.Items("playlists", "Playlists", it, more = moreFeed(paged("/playlists", PLAYLISTS, ::mediaItem)))
                }
            }
            perSection.awaitAll().flatten() + listOfNotNull(playlists.await())
        }
        return shelves.toFeed()
    }

    override suspend fun loadLibraryFeed(): Feed<Shelf> {
        server()
        val tabs = listOf(
            Tab(TAB_ALBUMS, "Albums"),
            Tab(TAB_ARTISTS, t("Artists", "Artistes")),
            Tab(TAB_TRACKS, t("Tracks", "Titres")),
            Tab(TAB_PLAYLISTS, "Playlists"),
        )
        return Feed(tabs) { tab ->
            val data: PagedData<Shelf> = when (tab?.id) {
                TAB_ARTISTS -> overSections(mapOf(TYPE to TYPE_ARTIST, SORT to "titleSort"), ::mediaItem)
                TAB_TRACKS -> overSections(mapOf(TYPE to TYPE_TRACK, SORT to "titleSort"), ::mediaItem)
                TAB_PLAYLISTS -> paged("/playlists", PLAYLISTS, ::mediaItem)
                else -> overSections(mapOf(TYPE to TYPE_ALBUM, SORT to "titleSort"), ::mediaItem)
            }
            data.toFeedData()
        }
    }

    override suspend fun loadSearchFeed(query: String): Feed<Shelf> {
        val q = query.trim().take(MAX_QUERY)
        if (q.isEmpty()) return emptyList<Shelf>().toFeed()
        val server = server()
        val sections = server.musicSections().map { it.key }.toSet()
        val container = server.get("/hubs/search", mapOf("query" to q, "limit" to SEARCH_LIMIT.toString()))
        val mapper = mapper(server)
        val shelves = container.array("Hub").objects().mapNotNull { hub ->
            val type = hub.optString("type")
            val metadata = hub.array("Metadata").objects().filter { item ->
                val section = item.str("librarySectionID")
                section == null || section in sections
            }
            val title = hub.str("title") ?: type
            when (type) {
                "track" -> metadata.mapNotNull { runCatching { mapper.track(it) }.getOrNull() }
                    .takeIf { it.isNotEmpty() }?.let { Shelf.Lists.Tracks("search-track", title, it) }
                "album", "artist", "playlist" -> metadata.mapNotNull { runCatching { mapper.item(it) }.getOrNull() }
                    .takeIf { it.isNotEmpty() }?.let { Shelf.Lists.Items("search-$type", title, it) }
                else -> null
            }
        }
        return shelves.toFeed()
    }

    // ------------------------------------------------------------ media details

    private suspend fun metadata(path: String): Pair<PlexMapper, JSONObject> {
        val server = server()
        val item = server.get(path).array("Metadata").objects().firstOrNull()
            ?: throw NoSuchElementException(t("Item not found on the Plex server", "Élément introuvable sur le serveur Plex"))
        return mapper(server) to item
    }

    private fun checkedId(id: String): String {
        require(id.matches(ID_PATTERN)) { t("Invalid Plex ID", "Identifiant Plex invalide") }
        return id
    }

    override suspend fun loadAlbum(album: Album): Album {
        val (mapper, json) = metadata("/library/metadata/${checkedId(album.id)}")
        return mapper.album(json)
    }

    override suspend fun loadTracks(album: Album): Feed<Track> =
        paged("/library/metadata/${checkedId(album.id)}/children") { m, j -> m.track(j) }.toFeed()

    override suspend fun loadFeed(album: Album): Feed<Shelf>? = null

    override suspend fun loadArtist(artist: Artist): Artist {
        val (mapper, json) = metadata("/library/metadata/${checkedId(artist.id)}")
        return mapper.artist(json)
    }

    override suspend fun loadFeed(artist: Artist): Feed<Shelf> {
        val id = checkedId(artist.id)
        val albumsPath = "/library/metadata/$id/children"
        val tracksPath = "/library/metadata/$id/allLeaves"
        val shelves = coroutineScope {
            val albums = async { first(albumsPath, limit = PAGE_SIZE) { m, j -> m.item(j) } }
            val tracks = async { first(tracksPath) { m, j -> m.track(j) } }
            listOfNotNull(
                tracks.await().takeIf { it.isNotEmpty() }?.let {
                    Shelf.Lists.Tracks("artist-tracks", t("Tracks", "Titres"), it, more = moreFeed(paged(tracksPath, map = ::mediaItem)))
                },
                albums.await().takeIf { it.isNotEmpty() }?.let {
                    Shelf.Lists.Items("artist-albums", "Albums", it, type = Shelf.Lists.Type.Grid,
                        more = moreFeed(paged(albumsPath, map = ::mediaItem)))
                },
            )
        }
        return shelves.toFeed()
    }

    override suspend fun loadPlaylist(playlist: Playlist): Playlist {
        val (mapper, json) = metadata("/playlists/${checkedId(playlist.id)}")
        return mapper.playlist(json)
    }

    override suspend fun loadTracks(playlist: Playlist): Feed<Track> =
        paged("/playlists/${checkedId(playlist.id)}/items") { m, j -> m.track(j) }.toFeed()

    override suspend fun loadFeed(playlist: Playlist): Feed<Shelf>? = null

    // ------------------------------------------------------------------ playback

    override suspend fun loadTrack(track: Track, isDownload: Boolean): Track {
        val (mapper, json) = metadata("/library/metadata/${checkedId(track.id)}")
        val loaded = mapper.track(json)
        return if (loaded.streamables.isEmpty()) {
            loaded.copy(isPlayable = Track.Playable.No(t("No audio file for this track on the server", "Aucun fichier audio pour ce titre sur le serveur")))
        } else {
            loaded
        }
    }

    override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media {
        require(streamable.id.startsWith("/library/parts/") || streamable.id.startsWith("/library/metadata/")) {
            t("Invalid Plex stream", "Flux Plex invalide")
        }
        val server = server()
        val url = server.url(streamable.id)
        val request = NetworkRequest(url = url, headers = server.authHeaders)
        return Streamable.Source.Http(request, quality = streamable.quality, title = streamable.title).toMedia()
    }

    override suspend fun loadFeed(track: Track): Feed<Shelf>? = null

    // --------------------------------------------------------------- likes

    override suspend fun isItemLiked(item: EchoMediaItem): Boolean {
        if (item !is Track) return false
        val (_, json) = metadata("/library/metadata/${checkedId(item.id)}")
        return (json.long("userRating") ?: 0L) >= LIKED_RATING
    }

    override suspend fun likeItem(item: EchoMediaItem, shouldLike: Boolean) {
        if (item !is Track) throw ClientException.NotSupported("like ${item::class.simpleName}")
        server().call(
            "PUT", "/:/rate",
            mapOf(
                "key" to checkedId(item.id),
                "identifier" to LIBRARY_IDENTIFIER,
                "rating" to if (shouldLike) LIKED_RATING.toString() else "-1",
            ),
        )
    }

    // ------------------------------------------------------------ play tracking

    override suspend fun getMarkAsPlayedDuration(details: TrackDetails): Long? {
        val total = details.totalDuration ?: details.track.duration ?: return MARK_PLAYED_MAX_MS
        return minOf(total / 2, MARK_PLAYED_MAX_MS)
    }

    override suspend fun onMarkAsPlayed(details: TrackDetails) {
        if (!isPlexTrack(details)) return
        server().get("/:/scrobble", mapOf("key" to checkedId(details.track.id), "identifier" to LIBRARY_IDENTIFIER))
    }

    override suspend fun onTrackChanged(details: TrackDetails?) {
        if (details != null) timeline(details, "playing")
    }

    override suspend fun onPlayingStateChanged(details: TrackDetails?, isPlaying: Boolean) {
        if (details != null) timeline(details, if (isPlaying) "playing" else "paused")
    }

    /** Shows the playback in the server's dashboard ("Now playing"). Best effort. */
    private suspend fun timeline(details: TrackDetails, state: String) {
        if (!isPlexTrack(details) || server == null) return
        val id = details.track.id.takeIf { it.matches(ID_PATTERN) } ?: return
        runCatching {
            server().get(
                "/:/timeline",
                mapOf(
                    "ratingKey" to id,
                    "key" to "/library/metadata/$id",
                    "state" to state,
                    "time" to details.currentPosition.coerceAtLeast(0).toString(),
                    "duration" to (details.totalDuration ?: details.track.duration)?.toString(),
                    "identifier" to LIBRARY_IDENTIFIER,
                ),
            )
        }
    }

    private fun isPlexTrack(details: TrackDetails) = details.track.extras.containsKey(PlexMapper.EXTRA_KEY)

    companion object {
        const val FORM_ACCOUNT = "plex_account"
        const val FORM_SERVER = "plex_server"
        const val KEY_CLIENT_ID = "client_id"
        private const val FALLBACK_CLIENT_ID = "echo-desktop-plex"

        const val PAGE_SIZE = 50
        const val SHELF_SIZE = 20
        const val SEARCH_LIMIT = 30
        const val MAX_QUERY = 200
        const val LIKED_RATING = 10L
        const val MARK_PLAYED_MAX_MS = 240_000L
        const val LIBRARY_IDENTIFIER = "com.plexapp.plugins.library"

        private const val START = "X-Plex-Container-Start"
        private const val SIZE = "X-Plex-Container-Size"
        private const val TYPE = "type"
        private const val SORT = "sort"
        private const val TYPE_ARTIST = "8"
        private const val TYPE_ALBUM = "9"
        private const val TYPE_TRACK = "10"
        private val PLAYLISTS = mapOf("playlistType" to "audio")

        private const val TAB_ALBUMS = "albums"
        private const val TAB_ARTISTS = "artists"
        private const val TAB_TRACKS = "tracks"
        private const val TAB_PLAYLISTS = "playlists"

        private val ID_PATTERN = Regex("^[0-9]{1,20}$")
    }
}
