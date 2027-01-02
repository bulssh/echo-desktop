package dev.echodesktop.app.ui.screens

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import dev.echodesktop.app.LikedTracks
import androidx.compose.foundation.lazy.LazyListState
import dev.echodesktop.app.ui.LocalPageMemory
import dev.echodesktop.app.ui.PageMemory
import dev.echodesktop.app.RadioSearch
import dev.echodesktop.app.RadioStation
import dev.echodesktop.app.ui.pageRoom
import dev.echodesktop.app.ui.LocalPageRoom
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.RowMargin
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.rowShape
import androidx.compose.ui.platform.LocalWindowInfo
import dev.echodesktop.core.playback.PlayerController
import androidx.compose.foundation.layout.widthIn
import dev.echodesktop.app.ui.components.MenuText
import androidx.compose.foundation.background
import dev.echodesktop.app.ui.hover
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.app.ui.components.TrackSort
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.TextButton
import dev.brahmkshatriya.echo.common.models.QuickSearchItem
import dev.brahmkshatriya.echo.common.clients.QuickSearchClient
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference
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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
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
    empty: (@Composable () -> Unit)? = null,
    extraHeader: @Composable () -> Unit = {},
    quickFirstShelf: Boolean = false,
    isHome: Boolean = false,
    /** Instead of the title. */
    header: (@Composable () -> Unit)? = null,
    arrange: ((List<Shelf>, Boolean) -> List<Shelf>)? = null,
    loader: suspend MusicExtension.() -> Result<Feed<Shelf>>,
) {
    // The library changes from the pages opened over it: it is always asked for again.
    val memory = if (isHome) LocalPageMemory.current else remember { PageMemory() }
    val state = remember(extension.id, title) {
        memory.keep("feed", extension.id, FeedState<Shelf>::isFresh) { FeedState(actions.pageScope, arrange = arrange) { extension.loader().getOrThrow() } }
    }
    LaunchedEffect(state, actions.navigator.refreshes) { state.loadFor(actions.navigator.refreshes) }
    FeedView(state, extension.id, actions, currentTrackId, header = header ?: {
        PageTitle(tr(title), subtitle, trailing = extraHeader)
    }, emptyText = emptyText, empty = empty, quickFirstShelf = quickFirstShelf, searchIn = extension.name, showFavourites = isHome,
        listState = remember(state) { memory.keep("list", state) { LazyListState() } })
}

@Composable
fun HomeScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?, player: PlayerController? = null) {
    val deezer = extension.id.contains("deezer", ignoreCase = true)
    // Desktop keeps the order of Deezer.
    val loved = remember(extension.id) { if (deezer && !IS_DESKTOP) AtomicReference<Playlist?>() else null }
    ExtensionFeedScreen(
        extension, actions, currentTrackId, "Home", subtitle = tr("Your music from {}", extension.name),
        empty = if (extension.id == dev.echodesktop.app.builtin.UnifiedExtension.ID || extension.id == dev.echodesktop.app.builtin.OfflineExtension.ID) ({ FirstSteps(actions) }) else null,
        quickFirstShelf = true, isHome = true,
        extraHeader = { HistoryLink(actions) },
        // The history is in the top bar, and the open page says that this is the home page.
        header = if (Look.material3 && player != null) ({ ResumeHero(player) { actions.nowPlayingOpen.value = true } }) else null,
        // Unified shows the home page of Deezer in a tab.
        arrange = if (deezer || extension.id == dev.echodesktop.app.builtin.UnifiedExtension.ID) ({ sections, more ->
            DeezerHome.arrange(sections, more).let { if (loved == null) it else DeezerHome.withLoved(it, loved.get()) }
        }) else null,
    ) {
        coroutineScope {
            val search = if (loved == null) null else async { withTimeoutOrNull(LOVED_WAIT_MS) { DeezerHome.loved(extension) } }
            val home = getAs<HomeFeedClient, Feed<Shelf>> { loadHomeFeed() }
            search?.await()?.let { loved?.set(it) }
            home
        }
    }
}

/** The home page does not wait longer than this for the playlist of liked tracks. */
private const val LOVED_WAIT_MS = 4_000L

/** "History" link at the top right of the home page. */
@Composable
private fun HistoryLink(actions: AppActions) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.clip(Corners.Pill).background(colors.hover).clickable { actions.navigator.open(Screen.History) }.padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(dev.echodesktop.app.ui.components.LineIcons.Clock, null, Modifier.size(18.dp))
        Text(tr("History"), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun LibraryScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?) {
    val own = rememberOwnFavourites(extension.id, actions) ?: return
    val kept = own.tracks
    if (kept != null && !own.hasLibrary) return FavouritesPage(kept, extension.id, actions, currentTrackId) { if (!Look.material3) PageTitle(tr("Library")) }
    ExtensionFeedScreen(extension, actions, currentTrackId, "Library",
        // The title and the tabs are above (LibraryTabs); so is the button for a new playlist.
        header = if (Look.material3) ({ Box(Modifier.padding(top = 12.dp)) }) else null, subtitle = tr("Your playlists, albums and artists in {}", extension.name), extraHeader = {
        if (actions.client(extension.id) is PlaylistEditClient) {
            SecondaryButton(onClick = { actions.dialog.value = DialogRequest.CreatePlaylist(extension.id) }) { Text(tr("New playlist")) }
        }
    }) { getAs<LibraryFeedClient, Feed<Shelf>> { loadLibraryFeed() } }
}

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
            Column(Modifier.padding(top = LocalPageRoom.current.top).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
            if (suggestions.isEmpty()) BeforeSearch(extension, actions, currentTrackId, recent, history)
        } else {
            val scope = rememberCoroutineScope()
            val state = remember(extension.id, q) { FeedState(scope, onPage = { first, page, ms -> if (first) searchResults(q, extension.id, page, ms) }) {
                // Countries, categories and stations together, as in the field of its pages.
                if (extension.id == RadioSearch.EXTENSION) actions.searchWhole(extension.id, q).getOrThrow().toFeed()
                else extension.getAs<SearchFeedClient, Feed<Shelf>> { loadSearchFeed(q) }.getOrThrow()
            } }
            LaunchedEffect(state, actions.navigator.refreshes) { state.load() }
            FeedView(state, extension.id, actions, currentTrackId, header = { PageTitle(tr("Results for “{}”", q)) })
        }
    }
}

/** The search page before a search: what was searched lately, then what the source offers to look through (genres, moods…). */
@Composable
private fun BeforeSearch(extension: MusicExtension, actions: AppActions, currentTrackId: String?, recent: List<String>, history: dev.echodesktop.app.ui.SearchHistory) {
    val memory = LocalPageMemory.current
    val state = remember(extension.id) {
        memory.keep("browse", extension.id, FeedState<Shelf>::isFresh) {
            // An empty search is how a source is asked for it; the one that has nothing to offer, or refuses, leaves the page as it is.
            FeedState(actions.pageScope) { extension.getAs<SearchFeedClient, Feed<Shelf>> { loadSearchFeed("") }.getOrElse { emptyList<Shelf>().toFeed() } }
        }
    }
    LaunchedEffect(state, actions.navigator.refreshes) { state.loadFor(actions.navigator.refreshes) }
    FeedView(state, extension.id, actions, currentTrackId, showErrors = false, header = {
        Column(Modifier.padding(horizontal = PageMargin).padding(top = if (IS_DESKTOP) 28.dp else 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (IS_DESKTOP) Text(tr("Search"), style = MaterialTheme.typography.headlineMedium)
            if (IS_DESKTOP) Text(tr("Search in {}", extension.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (recent.isNotEmpty()) RecentSearches(extension.id, recent, history)
        }
    }, empty = {
        if (recent.isEmpty()) Text(
            tr("Type the name of a track, an artist or an album"), Modifier.padding(horizontal = PageMargin, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    })
}

@Composable
private fun RecentSearches(extensionId: String, recent: List<String>, history: dev.echodesktop.app.ui.SearchHistory) {
    Row(Modifier.padding(top = if (IS_DESKTOP) 16.dp else 0.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Recent searches"), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = history::clear) { Text(tr("Clear")) }
    }
    if (Look.material3) {
        val shown = recent.take(RECENT_SHOWN)
        Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { i, h ->
                Row(
                    Modifier.fillMaxWidth().clip(rowShape(i == 0, i == shown.lastIndex)).background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { dev.echodesktop.app.ui.SearchModel.submit(extensionId, h) }.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(dev.echodesktop.app.ui.components.LineIcons.Clock, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(h, Modifier.weight(1f), maxLines = 1)
                    dev.echodesktop.app.ui.components.RoundButton(dev.echodesktop.app.ui.components.LineIcons.Close, tr("Remove from the recent searches"), size = 40.dp) { history.remove(h) }
                }
            }
        }
    } else androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        recent.take(RECENT_SHOWN).forEach { h ->
            SecondaryButton(onClick = { dev.echodesktop.app.ui.SearchModel.submit(extensionId, h) }) {
                Text(h)
                Icon(dev.echodesktop.app.ui.components.LineIcons.Close, tr("Remove from the recent searches"),
                    Modifier.padding(start = 8.dp).size(14.dp).clickable { history.remove(h) })
            }
        }
    }
}

/** What the source offers to look through comes after them. */
private const val RECENT_SHOWN = 8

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
    val narrow = LocalWindowInfo.current.containerDpSize.width < 640.dp
    Row(Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = if (Look.material3) 24.dp else 28.dp, bottom = 18.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = if (Look.material3 && narrow) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
        trailing()
    }
}

@Composable
fun FeedPageScreen(extensionId: String, title: String, feed: Feed<Shelf>, actions: AppActions, currentTrackId: String?, sourceName: String? = null) {
    val memory = LocalPageMemory.current
    val state = remember(feed) { memory.keep("feed", feed, FeedState<Shelf>::isFresh) { FeedState(actions.pageScope) { if (extensionId == RadioSearch.EXTENSION) RadioStation.tidy(feed, actions::keptStations) else feed } } }
    LaunchedEffect(state, actions.navigator.refreshes) { state.loadFor(actions.navigator.refreshes) }
    FeedView(state, extensionId, actions, currentTrackId, header = { PageTitle(tr(title)) }, searchIn = sourceName,
        listState = remember(state) { memory.keep("list", state) { LazyListState() } })
}

private val ENGLISH_COUNT = Regex("(\\d+) (?:songs?|tracks?)\\b", RegexOption.IGNORE_CASE)

/** Some extensions always write the number of tracks in English ("50 Songs"). */
internal fun inOurWords(subtitle: String) = ENGLISH_COUNT.replace(subtitle) { found ->
    found.groupValues[1].toIntOrNull()?.let { trCount(it, "{} track", "{} tracks") } ?: found.value
}

/** Album, artist, playlist, radio or user page. */
@Composable
fun MediaScreen(extension: MusicExtension, item: EchoMediaItem, actions: AppActions, currentTrackId: String?) {
    val scope = rememberCoroutineScope()
    val own = rememberOwnFavourites(extension.id, actions)
    var loaded by remember(item) { mutableStateOf(item) }
    var tracks by remember(item) { mutableStateOf<List<Track>?>(null) }
    var reload by remember(item) { mutableStateOf(0) }
    LaunchedEffect(item, reload, actions.navigator.refreshes) {
        val full = if (LikedTracks.owns(item)) item else when (item) {
            is Album -> extension.getIf<AlbumClient, EchoMediaItem> { loadAlbum(item) }
            is Playlist -> extension.getIf<PlaylistClient, EchoMediaItem> { loadPlaylist(item) }
            is Artist -> extension.getIf<ArtistClient, EchoMediaItem> { loadArtist(item) }
            is Radio -> extension.getIf<RadioClient, EchoMediaItem> { loadRadio(item) }
            else -> Result.success(item)
        }.getOrNull()
        if (full != null) { loaded = full; actions.refreshPin(extension.id, full) }
        tracks = actions.loadTracks(extension.id, loaded)
    }
    val state = remember(item) {
        FeedState<Shelf>(scope) {
            val current = loaded
            val feed = if (LikedTracks.owns(current)) null else when (current) {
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
    FeedView(state, extension.id, actions, currentTrackId, alreadyListed = listed, empty = { if (tracks?.isEmpty() == true) Text(tr("Nothing here yet"), Modifier.padding(horizontal = PageMargin, vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }, header = {
        Column {
            val narrow = LocalWindowInfo.current.containerDpSize.width < 600.dp
            val cover = dev.echodesktop.app.ui.components.PlaylistCovers.coverOf(extension.id, loaded)
            val buttons = @Composable {
                PageActions {
                    val all = tracks.orEmpty()
                    ActionButton(LineIcons.Play, tr("Play"), all.isNotEmpty(), main = true) { actions.playTracks(extension.id, all, 0, loaded) }
                    ActionButton(LineIcons.Shuffle, tr("Shuffle"), all.isNotEmpty()) { actions.playTracks(extension.id, all, 0, loaded, shuffle = true) }
                    if ((loaded is Playlist || loaded is Album) && actions.canDownload(extension.id, loaded)) {
                        // Asks the quality first (the qualities the tracks really offer), like the track menu.
                        ActionButton(LineIcons.ArrowDown, tr("Download"), all.isNotEmpty()) { actions.download(extension.id, loaded) }
                    }
                    if (loaded.isRadioSupported) ActionButton(LineIcons.Radio, tr("Radio")) { actions.actionsFor(extension.id, loaded).find { it.label == tr("Start radio") }?.run?.invoke() }
                    FollowButton(extension, loaded, actions)
                    PinButton(extension.id, loaded, actions)
                    val current = loaded
                    if (current is Playlist && current.isEditable && actions.client(extension.id) is PlaylistEditClient) {
                        val fixed = dev.echodesktop.app.builtin.LocalPlaylists.isFixed(current) // The liked tracks.
                        if (!fixed) ActionButton(LineIcons.Edit, tr("Edit")) { actions.dialog.value = DialogRequest.EditPlaylist(extension.id, current) { reload++ } }
                        ActionButton(LineIcons.Plus, tr("Add tracks")) { actions.dialog.value = DialogRequest.AddTracks(extension.id, current, tracks.orEmpty()) { reload++ } }
                        if (!fixed) ActionButton(LineIcons.Trash, tr("Delete")) {
                            actions.dialog.value = DialogRequest.Confirm(tr("Delete playlist"), tr("Delete \"{}\"? This cannot be undone.", current.title)) {
                                scope.launch {
                                    extension.getAs<PlaylistEditClient, Unit> { deletePlaylist(current) }
                                        .onSuccess { actions.refreshPin(extension.id, current, deleted = true); actions.navigator.back() }
                                        .onFailure { actions.reportError(it) }
                                }
                            }
                        }
                    }
                }
            }
            if (!IS_DESKTOP && narrow) Column(
                Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 8.dp, bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Cover(cover, 220.dp, Modifier.padding(bottom = 10.dp), shape = pageCoverShape(loaded))
                val centred = androidx.compose.ui.text.style.TextAlign.Center
                Text(loaded.title, style = MaterialTheme.typography.headlineMedium, textAlign = centred, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                loaded.subtitleWithE?.let { Text(inOurWords(it), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, textAlign = centred, maxLines = 2) }
                loaded.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it.take(400), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = centred, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                buttons()
            } else
            Row(Modifier.padding(start = PageMargin, end = PageMargin, top = if (Look.material3) 24.dp else 28.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(if (Look.material3) 32.dp else 24.dp), verticalAlignment = if (Look.material3) Alignment.CenterVertically else Alignment.Bottom) {
                Cover(dev.echodesktop.app.ui.components.PlaylistCovers.coverOf(extension.id, loaded),
                    if (Look.material3 && LocalWindowInfo.current.containerDpSize.width < 720.dp) 120.dp
                    else if (dev.echodesktop.app.ui.LocalUiPrefs.current.bigCover) 280.dp else if (Look.material3) 232.dp else 196.dp,
                    circle = loaded is Artist && !Look.material3, shape = if (Look.material3) pageCoverShape(loaded) else Corners.Item)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr(loaded.javaClass.simpleName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(loaded.title, style = if (Look.material3 && LocalWindowInfo.current.containerDpSize.width < 720.dp) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    loaded.subtitleWithE?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    loaded.description?.takeIf { it.isNotBlank() }?.let {
                        Text(it.take(400), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                    }
                    buttons()
                }
            }
            tracks?.let { original ->
                val total = original.sumOf { it.duration ?: 0 }
                if (original.isNotEmpty()) Row(Modifier.padding(horizontal = PageMargin), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(trCount(original.size, "{} track", "{} tracks") + " · ${formatDuration(total)}", Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    var open by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { open = true }) { Text(if (IS_DESKTOP) tr("Sort") + ": " + tr(sort.label) else tr(sort.label), maxLines = 1) }
                        androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
                            TrackSort.entries.forEach { s ->
                                androidx.compose.material3.DropdownMenuItem(text = { MenuText(tr(s.label)) }, onClick = { sort = s; open = false })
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
                modifier = Modifier.padding(horizontal = RowMargin), showAlbum = loaded !is Album, last = i == list.lastIndex,
                favourite = own?.holds(t), onFavourite = { actions.setFavourite(extension.id, t, own?.holds(t) == false) })
        }
    })
}

/** Line of buttons under the title of an album, artist or playlist. */
@Composable
private fun PageActions(content: @Composable () -> Unit) {
    if (!IS_DESKTOP && LocalWindowInfo.current.containerDpSize.width < 600.dp) return PhoneActions(Modifier.padding(top = 10.dp).widthIn(max = 420.dp), content)
    if (Look.material3) {
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    } else Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, main: Boolean = false, onClick: () -> Unit) = when {
    Look.material3 -> PageAction(icon, label, enabled, main, onClick)
    main -> Button(onClick = onClick, enabled = enabled) { Text(label) }
    else -> SecondaryButton(onClick = onClick, enabled = enabled) { Text(label) }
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

/** Keeps the page in front on the home page. */
@Composable
private fun PinButton(extensionId: String, item: EchoMediaItem, actions: AppActions) {
    val pinned = rememberPins(actions).any { it.extensionId == extensionId && it.item.id == item.id && it.item::class == item::class }
    ActionButton(if (pinned) LineIcons.PinFilled else LineIcons.Pin, tr(if (pinned) "Unpin from the home page" else "Pin to the home page")) { actions.togglePin(extensionId, item) }
}

@Composable
private fun FollowButton(extension: MusicExtension, item: EchoMediaItem, actions: AppActions) {
    if (LikedTracks.owns(item) || actions.client(extension.id) !is FollowClient) return
    val scope = rememberCoroutineScope()
    var following by remember(item) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(item) { following = extension.getAs<FollowClient, Boolean> { isFollowing(item) }.getOrNull() }
    val f = following ?: return
    ActionButton(if (f) LineIcons.HeartFilled else LineIcons.Heart, tr(if (f) "Following" else "Follow")) {
        scope.launch {
            extension.getAs<FollowClient, Unit> { followItem(item, !f) }.onSuccess { following = !f; Telemetry.preference("follow", !f, extension.id, item) }.onFailure { actions.reportError(it) }
        }
    }
}
