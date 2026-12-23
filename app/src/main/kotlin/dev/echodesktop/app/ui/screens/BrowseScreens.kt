package dev.echodesktop.app.ui.screens

import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.app.ui.components.TrackSort
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.TextButton
import dev.brahmkshatriya.echo.common.models.QuickSearchItem
import dev.brahmkshatriya.echo.common.clients.QuickSearchClient
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount

import kotlinx.coroutines.launch

import dev.echodesktop.app.ui.components.ItemAction

import dev.echodesktop.app.ui.DialogRequest
import dev.echodesktop.app.ui.editing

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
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
import dev.echodesktop.app.ui.Screen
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
    subtitle: String? = null,
    emptyText: String = "Nothing here yet",
    extraHeader: @Composable () -> Unit = {},
    quickFirstShelf: Boolean = false,
    loader: suspend MusicExtension.() -> Result<Feed<Shelf>>,
) {
    val scope = rememberCoroutineScope()
    val state = remember(extension.id, title) { FeedState(scope) { extension.loader().getOrThrow() } }
    LaunchedEffect(state, actions.navigator.refreshes) { state.load() }
    FeedView(state, extension.id, actions, currentTrackId, header = {
        PageTitle(tr(title), subtitle, trailing = extraHeader)
    }, emptyText = emptyText, quickFirstShelf = quickFirstShelf)
}

@Composable
fun HomeScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?) =
    ExtensionFeedScreen(
        extension, actions, currentTrackId, "Home", subtitle = tr("Your music from {}", extension.name),
        emptyText = "No music yet. Add music folders in the Offline extension settings, or install an extension.",
        quickFirstShelf = true,
        extraHeader = { HistoryLink(actions) },
    ) { getAs<HomeFeedClient, Feed<Shelf>> { loadHomeFeed() } }

/** "History" link at the top right of the home page. */
@Composable
private fun HistoryLink(actions: AppActions) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).clickable { actions.navigator.open(Screen.History) }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(dev.echodesktop.app.ui.components.LineIcons.Clock, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        Text(tr("History"), fontSize = 13.sp, color = colors.onSurfaceVariant)
    }
}

@Composable
fun LibraryScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?) =
    ExtensionFeedScreen(extension, actions, currentTrackId, "Library", subtitle = tr("Your playlists, albums and artists in {}", extension.name), extraHeader = {
        if (actions.client(extension.id) is PlaylistEditClient) {
            OutlinedButton(onClick = { actions.dialog.value = DialogRequest.CreatePlaylist(extension.id) }) { Text(tr("New playlist")) }
        }
    }) { getAs<LibraryFeedClient, Feed<Shelf>> { loadLibraryFeed() } }

@Composable
fun SearchScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?, history: dev.echodesktop.app.ui.SearchHistory, onSearched: (String) -> Unit) {
    val recent by history.items.collectAsState()
    // The field is in the top bar (SearchModel); this page shows suggestions, history and results.
    val model = dev.echodesktop.app.ui.SearchModel
    val query = model.query
    remember(extension.id) { model.syncTo(extension.id) }
    val q = model.submitted(extension.id)
    LaunchedEffect(extension.id, q) { if (q != null) onSearched(q) }
    LaunchedEffect(Unit) { if (q == null) model.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        // Suggestions from the extension (QuickSearchClient), refreshed 300 ms after the last keystroke.
        var suggestions by remember(extension.id) { mutableStateOf<List<QuickSearchItem>>(emptyList()) }
        // Escape hides the suggestions until the text changes.
        var dismissedFor by remember { mutableStateOf<String?>(null) }
        val dismissals = model.dismissals
        LaunchedEffect(dismissals) { if (dismissals > 0) { dismissedFor = query; suggestions = emptyList() } }
        LaunchedEffect(extension.id, query, q) {
            if (query.isBlank() || (q != null && query.trim() == q) || query == dismissedFor) { suggestions = emptyList(); return@LaunchedEffect }
            kotlinx.coroutines.delay(300)
            val found = extension.getIf<QuickSearchClient, List<QuickSearchItem>> { quickSearch(query.trim()) }
                .getOrNull().orEmpty().take(10)
            Telemetry.event("search.suggestions") { this["query"] = query.trim(); this["results"] = found.size; this["source"] = extension.id }
            if (query != dismissedFor) suggestions = found
        }
        if (suggestions.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                suggestions.forEach { s ->
                    TextButton(onClick = {
                        when (s) {
                            is QuickSearchItem.Query -> model.submit(extension.id, s.query)
                            is QuickSearchItem.Media -> actions.open(extension.id, s.media)
                        }
                    }) { Text(if (s is QuickSearchItem.Media) "${s.title}  ·  ${s.media::class.simpleName}" else s.title, maxLines = 1) }
                }
            }
        }
        if (q == null) {
            if (suggestions.isEmpty()) {
                Column(Modifier.padding(horizontal = 32.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr("Search"), style = MaterialTheme.typography.headlineMedium)
                    Text(tr("Search in {}", extension.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (recent.isNotEmpty()) {
                        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(tr("Recent searches"), style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = history::clear) { Text(tr("Clear")) }
                        }
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            recent.take(15).forEach { h ->
                                OutlinedButton(onClick = { model.submit(extension.id, h) }, shape = MaterialTheme.shapes.small) {
                                    Text(h)
                                    Icon(dev.echodesktop.app.ui.components.LineIcons.Close, tr("Remove from the recent searches"),
                                        Modifier.padding(start = 8.dp).size(14.dp).clickable { history.remove(h) })
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val scope = rememberCoroutineScope()
            val state = remember(extension.id, q) { FeedState(scope, onPage = { first, page, ms -> if (first) searchResults(q, extension.id, page, ms) }) { extension.getAs<SearchFeedClient, Feed<Shelf>> { loadSearchFeed(q) }.getOrThrow() } }
            LaunchedEffect(state, actions.navigator.refreshes) { state.load() }
            FeedView(state, extension.id, actions, currentTrackId, header = { PageTitle(tr("Results for “{}”", q)) })
        }
    }
}

private fun searchResults(query: String, extensionId: String, page: List<Shelf>, ms: Long) = Telemetry.event("search.results") {
    this["query"] = query
    this["results"] = page.sumOf { shelf -> if (shelf is Shelf.Lists<*>) shelf.list.size else 1 }
    this["sections"] = page.map { "${it.title} (${if (it is Shelf.Lists<*>) it.list.size else 1})" }
    this["source"] = extensionId
    durationMs = ms
}

/** Page title in the style of the mock-up: large, tight, with an optional muted line below. */
@Composable
fun PageTitle(title: String, subtitle: String? = null, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 28.dp, bottom = 18.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
        trailing()
    }
}

@Composable
fun FeedPageScreen(extensionId: String, title: String, feed: Feed<Shelf>, actions: AppActions, currentTrackId: String?) {
    val scope = rememberCoroutineScope()
    val state = remember(feed) { FeedState(scope) { feed } }
    LaunchedEffect(state, actions.navigator.refreshes) { state.load() }
    FeedView(state, extensionId, actions, currentTrackId, header = { PageTitle(tr(title)) })
}

/** Album, artist, playlist, radio or user page. */
@Composable
fun MediaScreen(extension: MusicExtension, item: EchoMediaItem, actions: AppActions, currentTrackId: String?) {
    val scope = rememberCoroutineScope()
    var loaded by remember(item) { mutableStateOf(item) }
    var tracks by remember(item) { mutableStateOf<List<Track>?>(null) }
    var reload by remember(item) { mutableStateOf(0) }
    LaunchedEffect(item, reload, actions.navigator.refreshes) {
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
    LaunchedEffect(state, actions.navigator.refreshes) { state.load() }
    val listed = remember(tracks) { tracks?.mapTo(HashSet()) { it.id }.orEmpty() }
    var sort by remember(item) { mutableStateOf(TrackSort.Original) }
    var reversed by remember(item) { mutableStateOf(false) }
    val list = remember(tracks, sort, reversed) { tracks?.let { sort.apply(it, reversed) }.orEmpty() }
    // Playlist editing works on the extension's order, so it is offered only when the list is not re-sorted.
    val editable = sort == TrackSort.Original && !reversed
    FeedView(state, extension.id, actions, currentTrackId, alreadyListed = listed, header = {
        Column {
            Row(Modifier.padding(start = 32.dp, end = 32.dp, top = 28.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
                Cover(loaded.cover, if (dev.echodesktop.app.ui.LocalUiPrefs.current.bigCover) 280.dp else 196.dp, circle = loaded is Artist,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr(loaded.javaClass.simpleName).uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(loaded.title, style = MaterialTheme.typography.headlineLarge, maxLines = 2)
                    loaded.subtitleWithE?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    loaded.description?.takeIf { it.isNotBlank() }?.let {
                        Text(it.take(400), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                    }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val all = tracks.orEmpty()
                        Button(onClick = { actions.playTracks(extension.id, all, 0, loaded) }, enabled = all.isNotEmpty()) { Text(tr("Play")) }
                        OutlinedButton(onClick = { actions.playTracks(extension.id, all, 0, loaded, shuffle = true) }, enabled = all.isNotEmpty()) { Text(tr("Shuffle")) }
                        if ((loaded is Playlist || loaded is Album) && extension.id != dev.echodesktop.app.builtin.OfflineExtension.ID) {
                            // Asks the quality first (the qualities the tracks really offer), like the track menu.
                            OutlinedButton(onClick = { actions.download(extension.id, loaded) }, enabled = all.isNotEmpty()) { Text(tr("Download")) }
                        }
                        if (loaded.isRadioSupported) OutlinedButton(onClick = { actions.actionsFor(extension.id, loaded).find { it.label == tr("Start radio") }?.run?.invoke() }) { Text(tr("Radio")) }
                        FollowButton(extension, loaded, actions)
                        val current = loaded
                        if (current is Playlist && current.isEditable && actions.client(extension.id) is PlaylistEditClient) {
                            val fixed = dev.echodesktop.app.builtin.LocalPlaylists.isFixed(current) // The liked tracks.
                            if (!fixed) OutlinedButton(onClick = { actions.dialog.value = DialogRequest.EditPlaylist(extension.id, current) { reload++ } }) { Text(tr("Edit")) }
                            OutlinedButton(onClick = { actions.dialog.value = DialogRequest.AddTracks(extension.id, current, tracks.orEmpty()) { reload++ } }) { Text(tr("Add tracks")) }
                            if (!fixed) OutlinedButton(onClick = {
                                actions.dialog.value = DialogRequest.Confirm(tr("Delete playlist"), tr("Delete \"{}\"? This cannot be undone.", current.title)) {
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
                if (original.isNotEmpty()) Row(Modifier.padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(trCount(original.size, "{} track", "{} tracks") + " · ${formatDuration(total)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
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
                if (list.isNotEmpty()) dev.echodesktop.app.ui.components.TrackTableHeader(Modifier.padding(horizontal = 24.dp), showAlbum = loaded !is Album)
            } ?: Box(Modifier.fillMaxWidth().padding(16.dp))
        }
    }, extraItems = {
        // One lazy item per track: a 1 000-track playlist only composes the rows on screen.
        itemsIndexed(list, contentType = { _, _ -> "track" }) { i, t ->
            dev.echodesktop.app.ui.components.TrackRow(t, i, t.id == currentTrackId,
                onClick = { actions.playTracks(extension.id, list, i, loaded) },
                actions = actions.actionsFor(extension.id, t) + (if (editable) playlistTrackActions(extension, loaded, list, i, actions, scope) { reload++ } else emptyList()),
                modifier = Modifier.padding(horizontal = 24.dp), showAlbum = loaded !is Album)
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
        extension.getAs<PlaylistEditClient, Unit> { editing(item, tracks) { block() } }.onSuccess { onChanged() }.onFailure { actions.reportError(it) }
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
            extension.getAs<FollowClient, Unit> { followItem(item, !f) }.onSuccess { following = !f; Telemetry.preference("follow", !f, extension.id, item) }.onFailure { actions.reportError(it) }
        }
    }) { Text(tr(if (f) "Following" else "Follow")) }
}
