package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.models.Radio
import dev.echodesktop.app.platform.copyText
import dev.echodesktop.app.LikedTracks
import dev.echodesktop.app.LikedTracks.playlistTracks
import dev.echodesktop.app.RadioSearch
import dev.echodesktop.app.RadioStation
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.echodesktop.core.extensions.WholeList
import dev.echodesktop.core.extensions.WholeList.loadWhole
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.app.i18n.tr

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HideClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.LoginClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.ui.components.folderList
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.clients.PlaylistEditClient
import dev.brahmkshatriya.echo.common.clients.SaveClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.components.ItemAction
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.screens.OwnFavourites
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import dev.echodesktop.core.library.Pin
import dev.echodesktop.core.library.ShelfFilter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** User actions shared by every screen. */
class AppActions(private val container: AppContainer, val navigator: Navigator) {
    private val scope get() = container.scope
    /** For what a page goes on loading when another one is opened over it. */
    internal val pageScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)

    /** What was last shown: a page that comes back has its rows at once, and stays where it was. */
    internal var lastPins: List<Pin> = emptyList()
    internal val lastFavourites = HashMap<String?, OwnFavourites>()
    private val player get() = container.player

    /** Loaded clients of music extensions, to show only the actions they support. */
    @Volatile private var clients: Map<String, ExtensionClient?> = emptyMap()

    /** Dialog currently shown (playlist picker, editor, confirmation). */
    val dialog = MutableStateFlow<DialogRequest?>(null)

    /** Full-window player and always-on-top mini player. */
    val nowPlayingOpen = MutableStateFlow(false)
    /** Whole screen, without the title bar; only while the full-window player is open. */
    val fullScreen = MutableStateFlow(false)
    val miniPlayerOpen = MutableStateFlow(false)

    /** Closes Echo and opens it again; set by the main window. */
    var restart: () -> Unit = {}

    init {
        scope.launch {
            container.extensions.music.collect { list ->
                clients = list.associate { it.id to it.instance.value().getOrNull() }
            }
        }
    }

    /** Loads the open page again (F5); local music folders are looked through first. */
    fun refresh() {
        scope.launch {
            val id = container.extensions.current.value?.id
            if (id == dev.echodesktop.app.builtin.OfflineExtension.ID || id == dev.echodesktop.app.builtin.UnifiedExtension.ID) {
                runCatching { container.rescanLocalMusic() }.onFailure { container.events.errors.emit(it) }
            }
            navigator.refresh()
        }
    }

    fun client(extensionId: String): ExtensionClient? = clients[extensionId]

    /** Music services that want an account and have none yet, for the home page of a new installation. */
    internal val toConnect = combine(container.extensions.music, container.users.currentUsers) { list, users ->
        list.filter { it.isEnabled && users[it.type to it.id] == null && it.instance.value().getOrNull() is LoginClient }
    }

    /** One more folder in the local music, which is then looked through. */
    fun addMusicFolder(folder: java.io.File) {
        val store = container.settings.forExtension(ExtensionType.MUSIC.name, OfflineExtension.ID)
        val before = store.getString(OfflineExtension.KEY_FOLDERS) ?: container.paths.musicFolder.path
        store.putString(OfflineExtension.KEY_FOLDERS, (folderList(before) + folder.path).distinct().joinToString(";"))
        refresh()
    }

    private fun requirePlayer() = player ?: run {
        scope.launch { container.events.messages.emit(Message("Audio engine unavailable: see the log file")) }
        null
    }

    fun playTracks(extensionId: String, tracks: List<Track>, start: Int, context: EchoMediaItem?, shuffle: Boolean = false) {
        requirePlayer()?.play(extensionId, tracks, start, context, shuffle)
    }

    fun open(extensionId: String, item: EchoMediaItem) {
        if (item is Track) playTracks(extensionId, listOf(item), 0, null)
        // A mix without a page of its own (Flow and the moods of Deezer): a touch plays it.
        else if (item is Radio) requirePlayer()?.startRadio(extensionId, item)
        else navigator.open(Screen.Media(extensionId, item))
    }

    /** Loads every track of a list item (album, playlist) and plays it. */
    fun playItem(extensionId: String, item: EchoMediaItem, shuffle: Boolean = false, mode: QueueMode = QueueMode.Replace) {
        scope.launch {
            if (item is Radio && mode == QueueMode.Replace && !shuffle) {
                requirePlayer()?.startRadio(extensionId, item)
                return@launch
            }
            val tracks = loadTracks(extensionId, item) ?: return@launch
            when (mode) {
                QueueMode.Replace -> playTracks(extensionId, tracks, 0, item, shuffle)
                QueueMode.Next -> requirePlayer()?.addNext(extensionId, tracks, item)
                QueueMode.Last -> requirePlayer()?.addToQueue(extensionId, tracks, item)
            }
        }
    }

    enum class QueueMode { Replace, Next, Last }

    suspend fun loadTracks(extensionId: String, item: EchoMediaItem): List<Track>? {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return null
        val result = when (item) {
            is Track -> Result.success(listOf(item))
            is Album -> ext.getAs<AlbumClient, List<Track>> { loadTracks(loadAlbum(item))?.loadWhole().orEmpty() }
            is Playlist -> ext.playlistTracks(item)
            is Radio -> ext.getAs<RadioClient, List<Track>> { loadTracks(loadRadio(item)).loadWhole(WholeList.MAX_MIX) }
            // Artist: the tracks of the first page of the artist feed (top tracks first), else a radio.
            is Artist -> ext.getAs<ArtistClient, List<Track>> {
                val feed = loadFeed(loadArtist(item))
                feed.getPagedData(feed.notSortTabs.firstOrNull()).pagedData.loadPage(null).data.flatMap { shelf ->
                    when (shelf) {
                        is Shelf.Lists.Tracks -> shelf.list
                        is Shelf.Item -> listOfNotNull(shelf.media as? Track)
                        else -> emptyList()
                    }
                }.distinctBy { it.id }
            }.map { tracks ->
                if (tracks.isEmpty() && item.isRadioSupported) {
                    player?.startRadio(extensionId, item)
                    return null
                }
                tracks
            }
        }
        return result.getOrElse { container.events.errors.emit(it); null }
    }

    private val installQuestion = Mutex()

    /** Asks before running the code of an extension file; false when refused. */
    suspend fun confirmInstall(eapk: dev.echodesktop.extensions.eapk.EapkFile): Boolean {
        val m = eapk.manifest
        val answer = CompletableDeferred<Boolean>()
        val installed = container.extensions.all.value.find { it.id == m.id }?.version
        // One question at a time when several files are opened together.
        return installQuestion.withLock {
            dialog.value = DialogRequest.InstallExtension(m.name, m.author, m.type.name, m.version, installed, eapk.sha256, answer)
            answer.await()
        }
    }

    /** Installs an extension file chosen by the user, after a confirmation. */
    suspend fun installExtension(file: java.io.File) {
        runCatching {
            val eapk = withContext(Dispatchers.IO) { dev.echodesktop.extensions.eapk.EapkFile.open(file) }
            if (confirmInstall(eapk)) container.fileExtensions.install(file) else null
        }.onSuccess { if (it != null) container.events.messages.emit(Message(tr("Installed {} {}", it.manifest.name, it.manifest.version))) }
            .onFailure { container.events.errors.emit(it) }
    }

    fun share(extensionId: String, item: EchoMediaItem) = scope.launch {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return@launch
        ext.getAs<ShareClient, String> { onShare(item) }
            .onSuccess {
                copyText(it)
                Telemetry.preference("share", true, extensionId, item)
                container.events.messages.emit(Message("Link copied to the clipboard"))
            }
            .onFailure { container.events.errors.emit(it) }
    }

    /** Not the files of this computer, which Unified shows too. */
    fun canDownload(extensionId: String, item: EchoMediaItem) =
        extensionId != dev.echodesktop.app.builtin.OfflineExtension.ID && item.extras[dev.echodesktop.app.builtin.OfflineExtension.KEY_LOCAL] != "true"

    fun actionsFor(extensionId: String, item: EchoMediaItem): List<ItemAction> = buildList {
        add(ItemAction(tr("Play"), LineIcons.Play) { if (item is Track) playTracks(extensionId, listOf(item), 0, null) else playItem(extensionId, item) })
        if (item is Track || item is Album || item is Playlist) {
            add(ItemAction(tr("Play next"), LineIcons.PlayNext) { playItem(extensionId, item, mode = QueueMode.Next) })
            add(ItemAction(tr("Add to queue"), LineIcons.QueueAdd) { playItem(extensionId, item, mode = QueueMode.Last) })
        }
        add(ItemAction.Separator)
        if (item !is Track) add(ItemAction(tr("Open"), LineIcons.Expand) { navigator.open(Screen.Media(extensionId, item)) })
        if (item.isRadioSupported) add(ItemAction(tr("Start radio"), LineIcons.Radio) { player?.startRadio(extensionId, item) })
        add(ItemAction(tr("Pin to the home page"), LineIcons.Pin, liveLabel = { isPinned(extensionId, item)?.let { tr(if (it) "Unpin from the home page" else "Pin to the home page") } }) {
            togglePin(extensionId, item)
        })
        if (item is Track) {
            item.album?.let { album -> add(ItemAction(tr("Go to album"), LineIcons.Disc) { navigator.open(Screen.Media(extensionId, album)) }) }
            item.artists.firstOrNull()?.let { artist -> add(ItemAction(tr("Go to artist"), LineIcons.User) { navigator.open(Screen.Media(extensionId, artist)) }) }
        }
        add(ItemAction.Separator)
        if (item.isShareable) add(ItemAction(tr("Copy link"), LineIcons.Link) { share(extensionId, item) })
        val client = client(extensionId)
        if (client is PlaylistEditClient && (item is Track || item is Album || item is Playlist)) {
            add(ItemAction(tr("Add to playlist…"), LineIcons.Plus) { dialog.value = DialogRequest.AddToPlaylist(extensionId, item) })
        }
        if (client is LikeClient && item.isLikeable) {
            add(ItemAction(tr("Like / unlike"), LineIcons.Heart, liveLabel = {
                label<LikeClient>(extensionId, "Like", "Unlike") { isItemLiked(item) }
            }) { toggleLike(extensionId, item) })
        }
        if (item is Track && client is TrackClient && client !is LikeClient) {
            add(ItemAction(tr("Add to favourites"), LineIcons.Heart, liveLabel = {
                withContext(Dispatchers.IO) { runCatching { container.favourites.contains(extensionId, item.id) }.getOrNull() }
                    ?.let { tr(if (it) "Remove from favourites" else "Add to favourites") }
            }) { toggleFavourite(extensionId, item) })
        }
        if (client is SaveClient && item.isSaveable) {
            add(ItemAction(tr("Save / remove from library"), LineIcons.Library, liveLabel = {
                label<SaveClient>(extensionId, "Save to the library", "Remove from the library") { isItemSaved(item) }
            }) { toggleSave(extensionId, item) })
        }
        if (client is HideClient && item.isHideable) {
            add(ItemAction(tr("Hide / show again"), LineIcons.Close, liveLabel = {
                label<HideClient>(extensionId, "Hide", "Show again") { isItemHidden(item) }
            }) { toggleHide(extensionId, item) })
        }
        if (item is Track) add(ItemAction(tr("Audio of this track…"), LineIcons.Volume) { dialog.value = DialogRequest.TrackAudio(extensionId, item) })
        if ((item is Track || item is Album || item is Playlist) && canDownload(extensionId, item)) {
            add(ItemAction(tr("Download"), LineIcons.Download) { download(extensionId, item) })
        }
    }

    /**
     * Right-click menu of a playlist in the sidebar: play, shuffle, queue, download, then the
     * editing actions the extension supports. [onChanged] runs after a rename / delete.
     */
    fun playlistMenu(extensionId: String, playlist: Playlist, onChanged: () -> Unit): List<ItemAction> = buildList {
        add(ItemAction(tr("Play"), LineIcons.Play) { playItem(extensionId, playlist) })
        add(ItemAction(tr("Shuffle"), LineIcons.Shuffle) { playItem(extensionId, playlist, shuffle = true) })
        add(ItemAction(tr("Play next"), LineIcons.PlayNext) { playItem(extensionId, playlist, mode = QueueMode.Next) })
        add(ItemAction(tr("Add to queue"), LineIcons.QueueAdd) { playItem(extensionId, playlist, mode = QueueMode.Last) })
        if (playlist.isRadioSupported) add(ItemAction(tr("Start radio"), LineIcons.Radio) { player?.startRadio(extensionId, playlist) })
        add(ItemAction.Separator)
        add(ItemAction(tr("Open"), LineIcons.Expand) { navigator.open(Screen.Media(extensionId, playlist)) })
        if (canDownload(extensionId, playlist)) {
            add(ItemAction(tr("Download"), LineIcons.Download) { download(extensionId, playlist) })
        }
        if (playlist.isShareable) add(ItemAction(tr("Copy link"), LineIcons.Link) { share(extensionId, playlist) })
        val client = client(extensionId)
        if (client is PlaylistEditClient && playlist.isEditable && !dev.echodesktop.app.builtin.LocalPlaylists.isFixed(playlist)) {
            add(ItemAction.Separator)
            add(ItemAction(tr("Rename / edit…"), LineIcons.Edit) { dialog.value = DialogRequest.EditPlaylist(extensionId, playlist, onChanged) })
            if (client is dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient) {
                add(ItemAction(tr("Change image…"), LineIcons.Image) { dialog.value = DialogRequest.EditPlaylist(extensionId, playlist, onChanged) })
            }
            add(ItemAction(tr("Delete"), LineIcons.Trash, destructive = true) {
                dialog.value = DialogRequest.Confirm(tr("Delete playlist"), tr("Delete \"{}\"? This cannot be undone.", playlist.title)) {
                    scope.launch {
                        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return@launch
                        ext.getAs<PlaylistEditClient, Unit> { deletePlaylist(playlist) }
                            .onSuccess {
                                refreshPin(extensionId, playlist, deleted = true)
                                val screen = navigator.current
                                if (screen is Screen.Media && screen.item.id == playlist.id) navigator.back()
                                onChanged()
                            }
                            .onFailure { container.events.errors.emit(it) }
                    }
                }
            })
        }
    }

    /** Name of a menu action from the current state of the item; null (generic name kept) when it cannot be read. */
    private suspend inline fun <reified C> label(
        extensionId: String, off: String, on: String, crossinline state: suspend C.() -> Boolean,
    ): String? {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return null
        return ext.getAs<C, Boolean> { state() }.getOrNull()?.let { tr(if (it) on else off) }
    }

    private fun toggleHide(extensionId: String, item: EchoMediaItem) = scope.launch {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return@launch
        ext.getAs<HideClient, Boolean> { val hidden = isItemHidden(item); hideItem(item, !hidden); !hidden }
            .onSuccess { container.events.messages.emit(Message(tr(if (it) "{} is hidden" else "{} is shown again", item.title))) }
            .onFailure { container.events.errors.emit(it) }
    }

    private fun toggleLike(extensionId: String, item: EchoMediaItem) = scope.launch {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return@launch
        ext.getAs<LikeClient, Boolean> { val liked = isItemLiked(item); likeItem(item, !liked); !liked }
            .onSuccess {
                Telemetry.preference("like", it, extensionId, item)
                container.events.messages.emit(Message(tr(if (it) "Liked {}" else "Removed like from {}", item.title)))
            }
            .onFailure { container.events.errors.emit(it) }
    }

    /**
     * Tells [onChange] the favourites Echo keeps for this source, now and at each change; once, with
     * no list, for a source that has likes of its own.
     */
    suspend fun followFavourites(extensionId: String, onChange: (OwnFavourites) -> Unit) {
        val client = container.extensions.music.mapNotNull { list -> list.find { it.id == extensionId } }.first().instance.value().getOrNull()
        if (client !is TrackClient || client is LikeClient) return onChange(OwnFavourites(null))
        val kept = withContext(Dispatchers.IO) { runCatching { container.favourites.of(extensionId) } }
            .getOrElse { container.events.errors.emit(it); return onChange(OwnFavourites(null)) }
        val shown = if (extensionId == RadioSearch.EXTENSION) kept.map { all -> all.map(RadioStation::named) } else kept
        shown.collect { onChange(OwnFavourites(it, hasLibrary = client is LibraryFeedClient)) }
    }

    fun setFavourite(extensionId: String, track: Track, favourite: Boolean) = scope.launch {
        withContext(Dispatchers.IO) { runCatching { container.favourites.set(extensionId, track, favourite) } }
            .onSuccess { Telemetry.preference("like", favourite, extensionId, track) }
            .onFailure { container.events.errors.emit(it) }
    }

    private fun toggleFavourite(extensionId: String, track: Track) = scope.launch {
        withContext(Dispatchers.IO) { runCatching { container.favourites.contains(extensionId, track.id) } }
            .onSuccess { setFavourite(extensionId, track, !it) }
            .onFailure { container.events.errors.emit(it) }
    }

    /** Null when the pins cannot be read. */
    suspend fun isPinned(extensionId: String, item: EchoMediaItem): Boolean? =
        withContext(Dispatchers.IO) { runCatching { container.pins.contains(extensionId, item) }.getOrNull() }

    fun togglePin(extensionId: String, item: EchoMediaItem) = scope.launch {
        withContext(Dispatchers.IO) { runCatching { !container.pins.contains(extensionId, item).also { container.pins.set(extensionId, item, !it) } } }
            .onSuccess {
                Telemetry.preference("pin", it, extensionId, item)
                // Unpinning is seen where it is done; the row may be on another page when something is pinned.
                if (it) container.events.messages.emit(Message(tr("{} pinned", item.title)))
            }
            .onFailure { container.events.errors.emit(it) }
    }

    /** A pinned item takes the name and the picture it has now, and leaves the home page once [deleted]. */
    suspend fun refreshPin(extensionId: String, item: EchoMediaItem, deleted: Boolean = false) = withContext(Dispatchers.IO) {
        runCatching { if (deleted) container.pins.set(extensionId, item, false) else container.pins.update(extensionId, item) }
    }

    /** Tells [onChange] what is pinned, now and at each change, without what comes from an extension that is not there. */
    suspend fun followPins(onChange: (List<Pin>) -> Unit) {
        val pins = withContext(Dispatchers.IO) { runCatching { container.pins.all() } }.getOrElse { return container.events.errors.emit(it) }
        combine(pins, container.extensions.music) { all, extensions ->
            val there = extensions.mapTo(HashSet()) { it.id }
            // The picture of the liked tracks is in the cache, which can be emptied: it is made again.
            all.filter { it.extensionId in there }.map { pin ->
                val item = pin.item
                when {
                    LikedTracks.owns(item) -> pin.copy(item = LikedTracks.playlist())
                    pin.extensionId == RadioSearch.EXTENSION && item is Track -> pin.copy(item = RadioStation.named(item))
                    else -> pin
                }
            }
        }.collect { onChange(it) }
    }

    /** Search of the songs heard on the radio, on the music service that knows them. */
    suspend fun songSearch(): SongSearch? {
        val service = container.songService() ?: return null
        return SongSearch(service.name) { query ->
            nowPlayingOpen.value = false
            container.extensions.select(service)
            SearchModel.submit(service.id, query)
            navigator.root(Screen.Search)
        }
    }

    private val radioSearch by lazy { RadioSearch(container.http, kept = ::keptStations) }

    /** Ids of the stations that are favourites or pinned. */
    internal fun keptStations(): Set<String> = runCatching {
        container.favourites.of(RadioSearch.EXTENSION).value.map { it.id } + container.pins.all().value.filter { it.extensionId == RadioSearch.EXTENSION }.map { it.item.id }
    }.getOrDefault(emptyList()).toSet()

    /** Read once: the list of the countries does not change while Echo is open. */
    private var countries: List<Shelf.Category> = emptyList()

    /** What the whole source has for [query]: for Radio Browser its countries, categories and stations together, tracks elsewhere. */
    suspend fun searchWhole(extensionId: String, query: String): Result<List<Shelf>> {
        if (extensionId == RadioSearch.EXTENSION) searchRadios(query).onSuccess { return Result.success(it) }
        return searchTracks(extensionId, query).map { if (it.isEmpty()) emptyList() else listOf(Shelf.Lists.Tracks("page-search", tr("Everywhere in {}", nameOf(extensionId)), it, type = Shelf.Lists.Type.Grid)) }
    }

    private fun nameOf(extensionId: String) = container.extensions.music.value.find { it.id == extensionId }?.name.orEmpty()

    private suspend fun searchRadios(query: String): Result<List<Shelf>> {
        val ext = container.extensions.music.value.find { it.id == RadioSearch.EXTENSION } ?: return Result.success(emptyList())
        if (countries.isEmpty()) countries = ext.getAs<HomeFeedClient, List<Shelf.Category>> {
            val feed = loadHomeFeed()
            feed.getPagedData(feed.notSortTabs.firstOrNull()).pagedData.loadPage(null).data
                .filterIsInstance<Shelf.Lists.Categories>().filter { it.id == RadioSearch.COUNTRIES }.flatMap { it.list }
        }.getOrDefault(emptyList())
        return withContext(Dispatchers.Default) {
            try {
                Result.success(radioSearch.find(query, countries))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /** First page of what the source finds for [query], tracks only; nothing if it cannot search. */
    private suspend fun searchTracks(extensionId: String, query: String): Result<List<Track>> {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return Result.success(emptyList())
        return ext.getIf<SearchFeedClient, List<Track>> {
            val feed = loadSearchFeed(query)
            ShelfFilter.tracks(feed.getPagedData(feed.notSortTabs.firstOrNull()).pagedData.loadPage(null).data)
        }.map { it.orEmpty() }
    }

    /** The lists Unified keeps itself are read again once an item enters or leaves them. */
    private fun refreshOwnList(extensionId: String) {
        val open = navigator.current
        val list = open == Screen.Library || open is Screen.FeedPage && open.extensionId == extensionId
        if (list && extensionId == dev.echodesktop.app.builtin.UnifiedExtension.ID) navigator.refresh()
    }

    private fun toggleSave(extensionId: String, item: EchoMediaItem) = scope.launch {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return@launch
        ext.getAs<SaveClient, Boolean> { val saved = isItemSaved(item); saveToLibrary(item, !saved); !saved }
            .onSuccess {
                Telemetry.preference("save", it, extensionId, item)
                refreshOwnList(extensionId)
                container.events.messages.emit(Message(tr(if (it) "Saved {}" else "Removed {} from the library", item.title)))
            }
            .onFailure { container.events.errors.emit(it) }
    }

    fun reportError(error: Throwable) {
        scope.launch { container.events.errors.emit(error) }
    }

    /** Asks the quality first (only the ones the track really offers), then downloads. */
    fun download(extensionId: String, item: EchoMediaItem) {
        dialog.value = DialogRequest.DownloadQuality(extensionId, item)
    }

    fun startDownload(extensionId: String, item: EchoMediaItem, quality: Int?) {
        container.downloads.enqueue(extensionId, item, targetQuality = quality)
        scope.launch { container.events.messages.emit(Message(tr("Added to downloads: {}", item.title))) }
    }
}
