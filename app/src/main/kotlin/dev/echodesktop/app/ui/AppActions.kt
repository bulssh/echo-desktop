package dev.echodesktop.app.ui

import dev.echodesktop.app.i18n.tr

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.PlaylistEditClient
import dev.brahmkshatriya.echo.common.clients.SaveClient
import kotlinx.coroutines.flow.MutableStateFlow
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.components.ItemAction
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import kotlinx.coroutines.launch
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** User actions shared by every screen. */
class AppActions(private val container: AppContainer, val navigator: Navigator) {
    private val scope get() = container.scope
    private val player get() = container.player

    /** Loaded clients of music extensions, to show only the actions they support. */
    @Volatile private var clients: Map<String, ExtensionClient?> = emptyMap()

    /** Dialog currently shown (playlist picker, editor, confirmation). */
    val dialog = MutableStateFlow<DialogRequest?>(null)

    /** Full-window player and always-on-top mini player. */
    val nowPlayingOpen = MutableStateFlow(false)
    val miniPlayerOpen = MutableStateFlow(false)

    init {
        scope.launch {
            container.extensions.music.collect { list ->
                clients = list.associate { it.id to it.instance.value().getOrNull() }
            }
        }
    }

    fun client(extensionId: String): ExtensionClient? = clients[extensionId]

    private fun requirePlayer() = player ?: run {
        scope.launch { container.events.messages.emit(Message("Audio engine unavailable: see the log file")) }
        null
    }

    fun playTracks(extensionId: String, tracks: List<Track>, start: Int, context: EchoMediaItem?, shuffle: Boolean = false) {
        requirePlayer()?.play(extensionId, tracks, start, context, shuffle)
    }

    fun open(extensionId: String, item: EchoMediaItem) {
        if (item is Track) playTracks(extensionId, listOf(item), 0, null)
        else navigator.open(Screen.Media(extensionId, item))
    }

    /** Loads every track of a list item (album, playlist) and plays it. */
    fun playItem(extensionId: String, item: EchoMediaItem, shuffle: Boolean = false, mode: QueueMode = QueueMode.Replace) {
        scope.launch {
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
            is Album -> ext.getAs<AlbumClient, List<Track>> { loadTracks(loadAlbum(item))?.loadAll().orEmpty() }
            is Playlist -> ext.getAs<PlaylistClient, List<Track>> { loadTracks(loadPlaylist(item)).loadAll() }
            else -> return null
        }
        return result.getOrElse { container.events.errors.emit(it); null }
    }

    fun share(extensionId: String, item: EchoMediaItem) = scope.launch {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return@launch
        ext.getAs<ShareClient, String> { onShare(item) }
            .onSuccess {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(it), null)
                container.events.messages.emit(Message("Link copied to the clipboard"))
            }
            .onFailure { container.events.errors.emit(it) }
    }

    fun actionsFor(extensionId: String, item: EchoMediaItem): List<ItemAction> = buildList {
        add(ItemAction(tr("Play")) { if (item is Track) playTracks(extensionId, listOf(item), 0, null) else playItem(extensionId, item) })
        if (item is Track || item is Album || item is Playlist) {
            add(ItemAction(tr("Play next")) { playItem(extensionId, item, mode = QueueMode.Next) })
            add(ItemAction(tr("Add to queue")) { playItem(extensionId, item, mode = QueueMode.Last) })
        }
        if (item !is Track) add(ItemAction(tr("Open")) { navigator.open(Screen.Media(extensionId, item)) })
        if (item.isRadioSupported) add(ItemAction(tr("Start radio")) { player?.startRadio(extensionId, item) })
        if (item is Track) {
            item.album?.let { album -> add(ItemAction(tr("Go to album")) { navigator.open(Screen.Media(extensionId, album)) }) }
            item.artists.firstOrNull()?.let { artist -> add(ItemAction(tr("Go to artist")) { navigator.open(Screen.Media(extensionId, artist)) }) }
        }
        if (item.isShareable) add(ItemAction(tr("Copy link")) { share(extensionId, item) })
        val client = client(extensionId)
        if (client is PlaylistEditClient && (item is Track || item is Album || item is Playlist)) {
            add(ItemAction(tr("Add to playlist…")) { dialog.value = DialogRequest.AddToPlaylist(extensionId, item) })
        }
        if (client is LikeClient && item is Track) add(ItemAction(tr("Like / unlike")) { toggleLike(extensionId, item) })
        if (client is SaveClient) add(ItemAction(tr("Save / remove from library")) { toggleSave(extensionId, item) })
        if ((item is Track || item is Album || item is Playlist) && extensionId != dev.echodesktop.app.builtin.OfflineExtension.ID) {
            add(ItemAction(tr("Download")) { download(extensionId, item) })
        }
    }

    private fun toggleLike(extensionId: String, item: EchoMediaItem) = scope.launch {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return@launch
        ext.getAs<LikeClient, Boolean> { val liked = isItemLiked(item); likeItem(item, !liked); !liked }
            .onSuccess { container.events.messages.emit(Message(if (it) "Liked ${item.title}" else "Removed like from ${item.title}")) }
            .onFailure { container.events.errors.emit(it) }
    }

    private fun toggleSave(extensionId: String, item: EchoMediaItem) = scope.launch {
        val ext = container.extensions.music.value.find { it.id == extensionId } ?: return@launch
        ext.getAs<SaveClient, Boolean> { val saved = isItemSaved(item); saveToLibrary(item, !saved); !saved }
            .onSuccess { container.events.messages.emit(Message(if (it) "Saved ${item.title}" else "Removed ${item.title} from the library")) }
            .onFailure { container.events.errors.emit(it) }
    }

    fun reportError(error: Throwable) {
        scope.launch { container.events.errors.emit(error) }
    }

    fun download(extensionId: String, item: EchoMediaItem) {
        container.downloads.enqueue(extensionId, item)
        scope.launch { container.events.messages.emit(Message("Added to downloads: ${item.title}")) }
    }
}
