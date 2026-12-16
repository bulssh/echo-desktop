package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.components.TrackSort
import androidx.compose.material3.TextButton
import dev.brahmkshatriya.echo.common.models.QuickSearchItem
import dev.brahmkshatriya.echo.common.clients.QuickSearchClient
import dev.echodesktop.app.i18n.tr

import kotlinx.coroutines.launch

import dev.echodesktop.app.ui.components.ItemAction

import dev.echodesktop.app.ui.DialogRequest

import dev.brahmkshatriya.echo.common.clients.FollowClient

import dev.brahmkshatriya.echo.common.clients.PlaylistEditClient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.FeedState
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.extensions.ExtensionCalls.getIf

@Composable
fun NoExtension(onOpenExtensions: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("No music extension enabled"), style = MaterialTheme.typography.headlineSmall)
        Text(tr("Echo is a player: install an extension (.eapk) or use the built-in Offline extension for your local files."))
        Button(onClick = onOpenExtensions) { Text(tr("Manage extensions")) }
    }
}

@Composable
fun ExtensionFeedScreen(
    extension: MusicExtension,
    actions: AppActions,
    currentTrackId: String?,
    title: String,
    emptyText: String = "Nothing here yet",
    extraHeader: @Composable () -> Unit = {},
    loader: suspend MusicExtension.() -> Result<Feed<Shelf>>,
) {
    val scope = rememberCoroutineScope()
    val state = remember(extension.id, title) { FeedState(scope) { extension.loader().getOrThrow() } }
    LaunchedEffect(state) { state.load() }
    FeedView(state, extension.id, actions, currentTrackId, header = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr(title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
            extraHeader()
        }
    }, emptyText = emptyText)
}

@Composable
fun HomeScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?) =
    ExtensionFeedScreen(
        extension, actions, currentTrackId, "Home",
        emptyText = "No music yet. Add music folders in the Offline extension settings, or install an extension.",
    ) { getAs<HomeFeedClient, Feed<Shelf>> { loadHomeFeed() } }

@Composable
fun LibraryScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?) =
    ExtensionFeedScreen(extension, actions, currentTrackId, "Library", extraHeader = {
        if (actions.client(extension.id) is PlaylistEditClient) {
            OutlinedButton(onClick = { actions.dialog.value = DialogRequest.CreatePlaylist(extension.id) }) { Text(tr("New playlist")) }
        }
    }) { getAs<LibraryFeedClient, Feed<Shelf>> { loadLibraryFeed() } }

/** Last search of each extension, kept while the app runs so that "Back" returns to the results. */
private val lastSearches = java.util.concurrent.ConcurrentHashMap<String, String>()

@Composable
fun SearchScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?, history: List<String>, onSearched: (String) -> Unit) {
    var query by remember(extension.id) { mutableStateOf(lastSearches[extension.id].orEmpty()) }
    var submitted by remember(extension.id) { mutableStateOf(lastSearches[extension.id]) }
    LaunchedEffect(extension.id, submitted) { submitted?.let { lastSearches[extension.id] = it } }
    val focus = remember { FocusRequester() }
    // Focus the field only for a new search, so that keys like Space keep controlling the player.
    LaunchedEffect(Unit) { if (submitted == null) runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { if (it.length <= 500) query = it },
            singleLine = true,
            placeholder = { Text(tr("Search in {}", extension.name)) },
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus).onPreviewKeyEvent {
                if (it.key == Key.Enter && query.isNotBlank()) { submitted = query.trim(); onSearched(query.trim()); true } else false
            },
        )
        val q = submitted
        // Suggestions from the extension (QuickSearchClient), refreshed 300 ms after the last keystroke.
        var suggestions by remember(extension.id) { mutableStateOf<List<QuickSearchItem>>(emptyList()) }
        LaunchedEffect(extension.id, query, q) {
            if (q != null && query.trim() == q) { suggestions = emptyList(); return@LaunchedEffect }
            kotlinx.coroutines.delay(300)
            suggestions = extension.getIf<QuickSearchClient, List<QuickSearchItem>> { quickSearch(query.trim()) }
                .getOrNull().orEmpty().take(12)
        }
        if (suggestions.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                suggestions.forEach { s ->
                    TextButton(onClick = {
                        when (s) {
                            is QuickSearchItem.Query -> { query = s.query; submitted = s.query; onSearched(s.query) }
                            is QuickSearchItem.Media -> actions.open(extension.id, s.media)
                        }
                    }) { Text(if (s is QuickSearchItem.Media) "${s.title}  ·  ${s.media::class.simpleName}" else s.title, maxLines = 1) }
                }
            }
        }
        if (q == null) {
            if (suggestions.isEmpty()) Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                history.take(15).forEach { h ->
                    OutlinedButton(onClick = { query = h; submitted = h }) { Text(h) }
                }
            }
        } else {
            val scope = rememberCoroutineScope()
            val state = remember(extension.id, q) { FeedState(scope) { extension.getAs<SearchFeedClient, Feed<Shelf>> { loadSearchFeed(q) }.getOrThrow() } }
            LaunchedEffect(state) { state.load() }
            FeedView(state, extension.id, actions, currentTrackId)
        }
    }
}

@Composable
fun FeedPageScreen(extensionId: String, title: String, feed: Feed<Shelf>, actions: AppActions, currentTrackId: String?) {
    val scope = rememberCoroutineScope()
    val state = remember(feed) { FeedState(scope) { feed } }
    LaunchedEffect(state) { state.load() }
    FeedView(state, extensionId, actions, currentTrackId, header = {
        Text(tr(title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
    })
}

/** Album, artist, playlist, radio or user page. */
@Composable
fun MediaScreen(extension: MusicExtension, item: EchoMediaItem, actions: AppActions, currentTrackId: String?) {
    val scope = rememberCoroutineScope()
    var loaded by remember(item) { mutableStateOf(item) }
    var tracks by remember(item) { mutableStateOf<List<Track>?>(null) }
    var reload by remember(item) { mutableStateOf(0) }
    LaunchedEffect(item, reload) {
        val full = when (item) {
            is Album -> extension.getIf<AlbumClient, EchoMediaItem> { loadAlbum(item) }
            is Playlist -> extension.getIf<PlaylistClient, EchoMediaItem> { loadPlaylist(item) }
            is Artist -> extension.getIf<ArtistClient, EchoMediaItem> { loadArtist(item) }
            is Radio -> extension.getIf<RadioClient, EchoMediaItem> { loadRadio(item) }
            else -> Result.success(item)
        }.getOrNull()
        if (full != null) loaded = full
        tracks = actions.loadTracks(extension.id, loaded)
    }
    val state = remember(item) {
        FeedState<Shelf>(scope) {
            val current = loaded
            val feed = when (current) {
                is Album -> extension.getIf<AlbumClient, Feed<Shelf>?> { loadFeed(current) }.getOrThrow()
                is Playlist -> extension.getIf<PlaylistClient, Feed<Shelf>?> { loadFeed(current) }.getOrThrow()
                is Artist -> extension.getIf<ArtistClient, Feed<Shelf>> { loadFeed(current) }.getOrThrow()
                else -> null
            }
            feed ?: emptyList<Shelf>().toFeed()
        }
    }
    LaunchedEffect(state) { state.load() }
    FeedView(state, extension.id, actions, currentTrackId, header = {
        Column {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Bottom) {
                Cover(loaded.cover, if (dev.echodesktop.app.ui.LocalUiPrefs.current.bigCover) 300.dp else 200.dp, circle = loaded is Artist)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(loaded.javaClass.simpleName.uppercase(), style = MaterialTheme.typography.labelMedium)
                    Text(loaded.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    loaded.subtitleWithE?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    loaded.description?.takeIf { it.isNotBlank() }?.let { Text(it.take(400), style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val list = tracks.orEmpty()
                        Button(onClick = { actions.playTracks(extension.id, list, 0, loaded) }, enabled = list.isNotEmpty()) { Text(tr("Play")) }
                        OutlinedButton(onClick = { actions.playTracks(extension.id, list, 0, loaded, shuffle = true) }, enabled = list.isNotEmpty()) { Text(tr("Shuffle")) }
                        if (loaded.isRadioSupported) OutlinedButton(onClick = { actions.actionsFor(extension.id, loaded).find { it.label == tr("Start radio") }?.run?.invoke() }) { Text(tr("Radio")) }
                        FollowButton(extension, loaded, actions)
                        val current = loaded
                        if (current is Playlist && current.isEditable && actions.client(extension.id) is PlaylistEditClient) {
                            OutlinedButton(onClick = { actions.dialog.value = DialogRequest.EditPlaylist(extension.id, current) { reload++ } }) { Text(tr("Edit")) }
                            OutlinedButton(onClick = { actions.dialog.value = DialogRequest.AddTracks(extension.id, current, tracks.orEmpty()) { reload++ } }) { Text(tr("Add tracks")) }
                            OutlinedButton(onClick = {
                                actions.dialog.value = DialogRequest.Confirm("Delete playlist", "Delete \"${current.title}\"? This cannot be undone.") {
                                    scope.launch {
                                        extension.getAs<PlaylistEditClient, Unit> { deletePlaylist(current) }
                                            .onSuccess { actions.navigator.back() }
                                            .onFailure { actions.reportError(it) }
                                    }
                                }
                            }) { Text(tr("Delete")) }
                        }
                    }
                }
            }
            tracks?.let { original ->
                val total = original.sumOf { it.duration ?: 0 }
                var sort by remember(item) { mutableStateOf(TrackSort.Original) }
                var reversed by remember(item) { mutableStateOf(false) }
                val list = remember(original, sort, reversed) { sort.apply(original, reversed) }
                if (original.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("{} tracks", original.size) + " · ${formatDuration(total)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    var open by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { open = true }) { Text(tr("Sort") + ": " + tr(sort.label)) }
                        androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
                            TrackSort.entries.forEach { s ->
                                androidx.compose.material3.DropdownMenuItem(text = { Text(tr(s.label)) }, onClick = { sort = s; open = false })
                            }
                        }
                    }
                    TextButton(onClick = { reversed = !reversed }) { Text(if (reversed) "↑" else "↓") }
                }
                // Playlist editing works on the extension's order, so it is offered only when the list is not re-sorted.
                val editable = sort == TrackSort.Original && !reversed
                list.forEachIndexed { i, t ->
                    dev.echodesktop.app.ui.components.TrackRow(t, i, t.id == currentTrackId,
                        onClick = { actions.playTracks(extension.id, list, i, loaded) },
                        actions = actions.actionsFor(extension.id, t) + (if (editable) playlistTrackActions(extension, loaded, list, i, actions, scope) { reload++ } else emptyList()),
                        modifier = Modifier.padding(horizontal = 8.dp))
                }
            } ?: Box(Modifier.fillMaxWidth().padding(16.dp))
        }
    })
}

/** Remove / move actions for tracks of an editable playlist. */
private fun playlistTrackActions(
    extension: MusicExtension, item: EchoMediaItem, tracks: List<Track>, index: Int, actions: AppActions,
    scope: kotlinx.coroutines.CoroutineScope, onChanged: () -> Unit,
): List<ItemAction> {
    if (item !is Playlist || !item.isEditable || actions.client(extension.id) !is PlaylistEditClient) return emptyList()
    fun edit(block: suspend PlaylistEditClient.() -> Unit) = scope.launch {
        extension.getAs<PlaylistEditClient, Unit> { block() }.onSuccess { onChanged() }.onFailure { actions.reportError(it) }
    }
    return buildList {
        add(ItemAction(tr("Remove from playlist")) { edit { removeTracksFromPlaylist(item, tracks, listOf(index)) } })
        if (index > 0) add(ItemAction(tr("Move up")) { edit { moveTrackInPlaylist(item, tracks, index, index - 1) } })
        if (index < tracks.lastIndex) add(ItemAction(tr("Move down")) { edit { moveTrackInPlaylist(item, tracks, index, index + 1) } })
    }
}

@Composable
private fun FollowButton(extension: MusicExtension, item: EchoMediaItem, actions: AppActions) {
    if (actions.client(extension.id) !is FollowClient) return
    val scope = rememberCoroutineScope()
    var following by remember(item) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(item) { following = extension.getAs<FollowClient, Boolean> { isFollowing(item) }.getOrNull() }
    val f = following ?: return
    OutlinedButton(onClick = {
        scope.launch {
            extension.getAs<FollowClient, Unit> { followItem(item, !f) }.onSuccess { following = !f }.onFailure { actions.reportError(it) }
        }
    }) { Text(tr(if (f) "Following" else "Follow")) }
}
