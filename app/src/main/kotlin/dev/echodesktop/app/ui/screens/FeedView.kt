package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.LocalPageHeader
import dev.echodesktop.app.ui.listRoom
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.RowMargin
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.hover
import dev.echodesktop.app.ui.pane
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.FeedState
import dev.echodesktop.app.ui.Screen
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.ErrorBox
import dev.echodesktop.app.ui.components.MediaCard
import dev.echodesktop.app.ui.components.SectionTitle
import dev.echodesktop.app.ui.components.TrackRow
import dev.echodesktop.app.ui.components.stationName
import dev.echodesktop.app.ui.components.TrackTableHeader
import dev.echodesktop.app.ui.components.menuItems
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.parseHex
import dev.echodesktop.core.library.ShelfFilter

private const val CATEGORY_PREVIEW = 24

/** From this many entries, looking through the page by eye is tedious. */
private const val LONG_PAGE = 10

/** Renders a feed of shelves with tabs, infinite scrolling and error handling. */
@Composable
fun FeedView(
    state: FeedState<Shelf>,
    extensionId: String,
    actions: AppActions,
    currentTrackId: String?,
    header: @Composable (() -> Unit)? = null,
    extraItems: (LazyListScope.() -> Unit)? = null,
    emptyText: String = "Nothing here yet",
    /** In place of [emptyText]. */
    empty: (@Composable () -> Unit)? = null,
    /** False on a page that did not ask for anything yet: a source that refuses shows nothing there. */
    showErrors: Boolean = true,
    quickFirstShelf: Boolean = false,
    /** Tracks the page already lists above the feed: a shelf holding only these is not repeated. */
    alreadyListed: Set<String> = emptySet(),
    /** Name of the source, for a page that can be long: it gets a search field if Echo keeps the favourites of the source. */
    searchIn: String? = null,
    /** On the home page: what is pinned, then the favourites kept by Echo, come first. */
    showFavourites: Boolean = false,
    search: PageSearch = remember(state) { PageSearch() },
    listState: LazyListState = rememberLazyListState(),
) {
    val own = rememberOwnFavourites(extensionId, actions)
    val pins = if (showFavourites) rememberPins(actions) else emptyList()
    SearchWhileTyping(search, extensionId, searchIn != null && own?.tracks != null, actions)
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.items.size) { if (nearEnd) state.loadMore() }

    val shown = remember(state, search) { derivedStateOf { search.results(state.items) } }
    val trackItemsState = remember(shown) {
        derivedStateOf { shown.value.filterIsInstance<Shelf.Item>().mapNotNull { it.media as? Track } }
    }
    val searchable = own?.tracks != null && searchIn != null &&
        remember(state, search, showFavourites) { derivedStateOf { showFavourites || search.active || ShelfFilter.size(state.items) >= LONG_PAGE } }.value
    // Track shelves opened with "Show all", by position in the feed.
    var expanded by remember(state, search.query) { mutableStateOf(emptySet<Int>()) }
    val entries = remember(shown, search.query, alreadyListed) { derivedStateOf { feedEntries(shown.value, expanded, alreadyListed) } }
    val above = LocalPageHeader.current
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = listRoom(24.dp)) {
            if (above != null) item("above") { above() }
            if (header != null) item("header") { header() }
            if (searchable) item("search") { PageSearchField(search, searchIn.orEmpty(), Modifier.padding(start = PageMargin, end = PageMargin, top = if (showFavourites && Look.material3) 12.dp else 0.dp, bottom = 12.dp)) }
            if (pins.isNotEmpty() && !search.active) item("pins") { PinnedRow(pins, actions) }
            val favourites = own?.tracks.orEmpty()
            if (showFavourites && favourites.isNotEmpty() && !search.active) item("favourites") { FavouritesRow(favourites, extensionId, actions) }
            extraItems?.invoke(this)
            if (state.tabs.size > 1) {
                item("tabs") {
                    LazyRow(Modifier.padding(bottom = if (Look.material3) 12.dp else 0.dp), contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                        itemsIndexed(state.tabs) { _, tab ->
                            ChoiceChip(selected = tab == state.selectedTab, onClick = { state.selectTab(tab) }, label = { Text(tab.title) })
                        }
                    }
                }
            }
            val buttons = state.buttons
            if (buttons?.showPlayAndShuffle == true) {
                item("play-buttons") {
                    val tracks = buttons.customTrackList ?: state.items.filterIsInstance<Shelf.Item>().mapNotNull { it.media as? Track }
                    Row(Modifier.padding(horizontal = PageMargin, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { actions.playTracks(extensionId, tracks, 0, null) }, enabled = tracks.isNotEmpty()) { Text(tr("Play")) }
                        SecondaryButton(onClick = { actions.playTracks(extensionId, tracks, 0, null, shuffle = true) }, enabled = tracks.isNotEmpty()) { Text(tr("Shuffle")) }
                    }
                }
            }
            // Track shelves are split into one lazy item per row: composing a 10-50 row shelf as a
            // single item made vertical scrolling of the home page stutter when it came into view.
            items(entries.value, contentType = { it.contentType }) { entry ->
                when (entry) {
                    is FeedEntry.Whole -> if (quickFirstShelf && !Look.material3 && entry.index == 0 && entry.shelf is Shelf.Lists.Items && entry.shelf.list.size >= 3) {
                        QuickTiles(entry.shelf, extensionId, actions)
                    } else {
                        ShelfView(entry.shelf, extensionId, actions, currentTrackId, trackItemsState.value, own)
                    }
                    is FeedEntry.Categories -> CategoryChips(entry.list, extensionId, actions)
                    is FeedEntry.TracksHeader -> Column {
                        SectionTitle(entry.shelf.title, onMore = entry.shelf.more?.let { { actions.navigator.open(Screen.FeedPage(extensionId, entry.shelf.title, it)) } })
                        TrackTableHeader(Modifier.padding(horizontal = RowMargin))
                    }
                    is FeedEntry.TracksToggle -> SecondaryButton(
                        onClick = { expanded = if (entry.open) expanded - entry.index else expanded + entry.index }, modifier = Modifier.padding(horizontal = PageMargin, vertical = 8.dp),
                    ) { Text(if (entry.open) tr("Show less") else tr("Show all ({})", entry.size)) }
                    is FeedEntry.TrackLine -> {
                        val track = entry.shelf.list[entry.row]
                        val itemActions = remember(track) { actions.actionsFor(extensionId, track) }
                        TrackRow(track, entry.row, track.id == currentTrackId, onClick = { actions.playTracks(extensionId, entry.shelf.list, entry.row, null) },
                            actions = itemActions, modifier = Modifier.padding(horizontal = RowMargin), last = entry.last,
                            favourite = own?.holds(track), onFavourite = { actions.setFavourite(extensionId, track, own?.holds(track) == false) })
                    }
                }
            }
            item("footer") {
                when {
                    search.active && search.error != null -> ErrorBox(search.error!!, onRetry = null)
                    search.active && !state.isLoading && !state.hasMore && !search.searching && entries.value.isEmpty() ->
                        Text(tr("No results"), Modifier.padding(horizontal = PageMargin, vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.error != null -> if (showErrors) ErrorBox(state.error!!, onRetry = { state.retry() }) else empty?.invoke()
                    state.isLoading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { dev.echodesktop.app.ui.components.Spinner(tag = "feed") }
                    state.items.isEmpty() -> if (empty != null) empty() else Text(tr(emptyText), Modifier.padding(horizontal = PageMargin, vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (dev.echodesktop.app.ui.LocalUiPrefs.current.scrollbar) VerticalScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp))
    }
}

@Composable
private fun ShelfView(shelf: Shelf, extensionId: String, actions: AppActions, currentTrackId: String?, siblingTracks: List<Track>, own: OwnFavourites?) {
    when (shelf) {
        is Shelf.Item -> {
            val media = shelf.media
            if (media is Track) {
                // The row's own instance first: equal copies of a track (the same song twice) must
                // start at the clicked one. A track missing from the list plays alone instead of the
                // list's first track.
                val index = siblingTracks.indexOfFirst { it === media }.takeIf { it >= 0 } ?: siblingTracks.indexOf(media)
                TrackRow(media, index.takeIf { it >= 0 }, media.id == currentTrackId,
                    onClick = {
                        if (index >= 0) actions.playTracks(extensionId, siblingTracks, index, null)
                        else actions.playTracks(extensionId, listOf(media), 0, null)
                    },
                    actions = actions.actionsFor(extensionId, media), modifier = Modifier.padding(horizontal = RowMargin), last = index == siblingTracks.lastIndex,
                    favourite = own?.holds(media), onFavourite = { actions.setFavourite(extensionId, media, own?.holds(media) == false) })
            } else androidx.compose.foundation.ContextMenuArea(items = { actions.actionsFor(extensionId, media).menuItems() }) {
                Row(Modifier.fillMaxWidth().clickable { actions.open(extensionId, media) }.padding(horizontal = PageMargin, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(dev.echodesktop.app.ui.components.PlaylistCovers.coverOf(extensionId, media), 56.dp, shape = if (Look.material3) dev.echodesktop.app.ui.components.kindShape(media, Corners.Item)
                        else if (media is dev.brahmkshatriya.echo.common.models.Artist) Corners.Pill else Corners.Item)
                    Column {
                        Text(media.title, fontWeight = FontWeight.Medium)
                        media.subtitleWithE?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
        is Shelf.Category, is Shelf.Lists.Tracks -> Unit // Laid out by FeedView (FeedEntry).
        is Shelf.Lists.Items -> Column {
            SectionTitle(shelf.title, onMore = shelf.more?.let { { actions.navigator.open(Screen.FeedPage(extensionId, shelf.title, it)) } })
            val rowState = rememberLazyListState()
            Column {
                LazyRow(state = rowState, contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(if (Look.material3) 12.dp else 18.dp)) {
                    itemsIndexed(shelf.list) { place, item ->
                        MediaCard(item, place = place, extensionId = extensionId, onClick = { actions.open(extensionId, item) }, actions = remember(item) { actions.actionsFor(extensionId, item) },
                            onPlay = { if (item is Track) actions.playTracks(extensionId, listOf(item), 0, null) else actions.playItem(extensionId, item) })
                    }
                }
                HorizontalScrollbar(rememberScrollbarAdapter(rowState), Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 6.dp))
            }
        }
        is Shelf.Lists.Categories -> Column {
            // A grid that wraps (countries, genres, languages…), not one endless line.
            val list = remember(shelf) { shelf.list.filter { it.title.isNotBlank() } }
            var expanded by remember(shelf) { mutableStateOf(false) }
            val shown = if (expanded) list else list.take(CATEGORY_PREVIEW)
            SectionTitle(shelf.title + if (list.size > CATEGORY_PREVIEW) "  ·  ${list.size}" else "",
                onMore = shelf.more?.let { { actions.navigator.open(Screen.FeedPage(extensionId, shelf.title, it)) } })
            CategoryChips(shown, extensionId, actions)
            if (list.size > CATEGORY_PREVIEW) {
                SecondaryButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.padding(horizontal = PageMargin, vertical = 8.dp),
                ) { Text(if (expanded) tr("Show less") else tr("Show all ({})", list.size)) }
            }
        }
    }
}

/** Categories side by side, on as many lines as needed, in line with the rest of the page. */
@Composable
private fun CategoryChips(list: List<Shelf.Category>, extensionId: String, actions: AppActions) {
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = PageMargin - 4.dp)) {
        list.forEach { category ->
            CategoryChip(category) { category.feed?.let { actions.navigator.open(Screen.FeedPage(extensionId, category.title, it)) } }
        }
    }
}

@Composable
private fun CategoryChip(category: Shelf.Category, onClick: () -> Unit) {
    val color = category.backgroundColor?.let(::parseHex) ?: MaterialTheme.colorScheme.pane
    Surface(color = color, shape = Corners.Item, modifier = Modifier.padding(4.dp).clip(Corners.Item).clickable(onClick = onClick),
        contentColor = if (category.backgroundColor != null) Color.White else MaterialTheme.colorScheme.onSurface) {
        Text(category.title, Modifier.padding(horizontal = 18.dp, vertical = 16.dp), fontWeight = FontWeight.SemiBold, fontSize = TextSize.Body)
    }
}

/** First shelf of the home page as wide tiles (cover, title, play), up to three per row. */
@Composable
private fun QuickTiles(shelf: Shelf.Lists.Items, extensionId: String, actions: AppActions) {
    Column {
        SectionTitle(shelf.title, onMore = shelf.more?.let { { actions.navigator.open(Screen.FeedPage(extensionId, shelf.title, it)) } })
        BoxWithConstraints(Modifier.padding(horizontal = PageMargin)) {
            // Below this width a tile has no room left for its title.
            val columns = (maxWidth / 190.dp).toInt().coerceIn(1, 3)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                shelf.list.take(6).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { item -> QuickTile(item, extensionId, actions, Modifier.weight(1f)) }
                        repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTile(item: dev.brahmkshatriya.echo.common.models.EchoMediaItem, extensionId: String, actions: AppActions, modifier: Modifier) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    // Right-click opens the same menu as the cards (play next, queue, radio, like, download…).
    // The caller's modifier (weight) goes on this box: inside ContextMenuArea it would be lost.
    Box(modifier) { androidx.compose.foundation.ContextMenuArea(items = { actions.actionsFor(extensionId, item).menuItems() }) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).clip(Corners.Item)
            .background(if (hovered) colors.hover else colors.pane)
            .hoverable(interaction)
            .clickable { actions.open(extensionId, item) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(dev.echodesktop.app.ui.components.PlaylistCovers.coverOf(extensionId, item), 64.dp, shape = RoundedCornerShape(0.dp), circle = false, name = (item as? Track)?.stationName)
        Text(item.title, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = TextSize.Body)
        Box(
            Modifier.padding(end = 10.dp).size(30.dp).clip(Corners.Pill)
                .background(if (hovered) colors.primary else Color.Transparent)
                .clickable { if (item is Track) actions.playTracks(extensionId, listOf(item), 0, null) else actions.playItem(extensionId, item) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(LineIcons.Play, tr("Play"), Modifier.size(15.dp), tint = if (hovered) colors.onPrimary else colors.onSurface)
        }
    }
    } }
}

/** One lazy item of a feed: a whole shelf, or the header and the rows of a track shelf. */
private sealed interface FeedEntry {
    val contentType: Any
    data class Categories(val list: List<Shelf.Category>) : FeedEntry { override val contentType: Any get() = "categories" }
    data class Whole(val index: Int, val shelf: Shelf) : FeedEntry { override val contentType: Any get() = shelf::class }
    data class TracksHeader(val shelf: Shelf.Lists.Tracks) : FeedEntry { override val contentType: Any get() = "tracks-header" }
    data class TrackLine(val shelf: Shelf.Lists.Tracks, val row: Int, val last: Boolean) : FeedEntry { override val contentType: Any get() = "track-row" }
    data class TracksToggle(val index: Int, val size: Int, val open: Boolean) : FeedEntry { override val contentType: Any get() = "tracks-toggle" }
}

private fun feedEntries(shelves: List<Shelf>, expanded: Set<Int>, alreadyListed: Set<String>): List<FeedEntry> = buildList {
    shelves.forEachIndexed { i, shelf ->
        if (shelf is Shelf.Lists.Tracks) {
            if (shelf.more == null && alreadyListed.isNotEmpty() && shelf.list.all { it.id in alreadyListed }) return@forEachIndexed
            add(FeedEntry.TracksHeader(shelf))
            val preview = if (shelf.type == Shelf.Lists.Type.Grid) 50 else 10
            val open = i in expanded
            val shown = if (open) shelf.list.size else minOf(shelf.list.size, preview)
            repeat(shown) { add(FeedEntry.TrackLine(shelf, it, last = it == shown - 1)) }
            if (shelf.list.size > preview) add(FeedEntry.TracksToggle(i, shelf.list.size, open))
        } else if (shelf is Shelf.Category) {
            // Neighbours share a line that wraps, instead of one line each.
            val before = lastOrNull() as? FeedEntry.Categories
            if (before != null) set(lastIndex, FeedEntry.Categories(before.list + shelf)) else add(FeedEntry.Categories(listOf(shelf)))
        } else {
            add(FeedEntry.Whole(i, shelf))
        }
    }
}
