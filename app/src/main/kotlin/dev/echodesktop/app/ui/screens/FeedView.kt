package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import dev.echodesktop.app.ui.components.parseHex

/** Renders a feed of shelves with tabs, infinite scrolling and error handling. */
@Composable
fun FeedView(
    state: FeedState<Shelf>,
    extensionId: String,
    actions: AppActions,
    currentTrackId: String?,
    header: @Composable (() -> Unit)? = null,
    emptyText: String = "Nothing here yet",
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.items.size) { if (nearEnd) state.loadMore() }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (header != null) item("header") { header() }
            if (state.tabs.size > 1) {
                item("tabs") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(state.tabs) { _, tab ->
                            FilterChip(selected = tab == state.selectedTab, onClick = { state.selectTab(tab) }, label = { Text(tab.title) })
                        }
                    }
                }
            }
            val buttons = state.buttons
            if (buttons?.showPlayAndShuffle == true) {
                item("play-buttons") {
                    val tracks = buttons.customTrackList ?: state.items.filterIsInstance<Shelf.Item>().mapNotNull { it.media as? Track }
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { actions.playTracks(extensionId, tracks, 0, null) }, enabled = tracks.isNotEmpty()) { Text(tr("Play")) }
                        OutlinedButton(onClick = { actions.playTracks(extensionId, tracks, 0, null, shuffle = true) }, enabled = tracks.isNotEmpty()) { Text(tr("Shuffle")) }
                    }
                }
            }
            val trackItems = state.items.filterIsInstance<Shelf.Item>().mapNotNull { it.media as? Track }
            itemsIndexed(state.items) { _, shelf ->
                ShelfView(shelf, extensionId, actions, currentTrackId, trackItems)
            }
            item("footer") {
                when {
                    state.error != null -> ErrorBox(state.error!!, onRetry = { state.retry() })
                    state.isLoading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    state.items.isEmpty() -> Text(tr(emptyText), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (dev.echodesktop.app.ui.LocalUiPrefs.current.scrollbar) VerticalScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 2.dp))
    }
}

@Composable
private fun ShelfView(shelf: Shelf, extensionId: String, actions: AppActions, currentTrackId: String?, siblingTracks: List<Track>) {
    when (shelf) {
        is Shelf.Item -> {
            val media = shelf.media
            if (media is Track) {
                val index = siblingTracks.indexOf(media)
                TrackRow(media, null, media.id == currentTrackId,
                    onClick = { actions.playTracks(extensionId, siblingTracks, index.coerceAtLeast(0), null) },
                    actions = actions.actionsFor(extensionId, media), modifier = Modifier.padding(horizontal = 8.dp))
            } else {
                Row(Modifier.fillMaxWidth().clickable { actions.open(extensionId, media) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(media.cover, 56.dp, circle = media is dev.brahmkshatriya.echo.common.models.Artist)
                    Column {
                        Text(media.title, fontWeight = FontWeight.Medium)
                        media.subtitleWithE?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
        is Shelf.Category -> CategoryChip(shelf) { shelf.feed?.let { actions.navigator.open(Screen.FeedPage(extensionId, shelf.title, it)) } }
        is Shelf.Lists.Tracks -> Column {
            SectionTitle(shelf.title, onMore = shelf.more?.let { { actions.navigator.open(Screen.FeedPage(extensionId, shelf.title, it)) } })
            shelf.list.take(if (shelf.type == Shelf.Lists.Type.Grid) 50 else 10).forEachIndexed { i, track ->
                TrackRow(track, i, track.id == currentTrackId, onClick = { actions.playTracks(extensionId, shelf.list, i, null) },
                    actions = actions.actionsFor(extensionId, track), modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
        is Shelf.Lists.Items -> Column {
            SectionTitle(shelf.title, onMore = shelf.more?.let { { actions.navigator.open(Screen.FeedPage(extensionId, shelf.title, it)) } })
            val rowState = rememberLazyListState()
            Column {
                LazyRow(state = rowState, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    itemsIndexed(shelf.list) { _, item ->
                        MediaCard(item, onClick = { actions.open(extensionId, item) }, actions = actions.actionsFor(extensionId, item))
                    }
                }
                HorizontalScrollbar(rememberScrollbarAdapter(rowState), Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
        }
        is Shelf.Lists.Categories -> Column {
            SectionTitle(shelf.title)
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(shelf.list) { _, category ->
                    CategoryChip(category) { category.feed?.let { actions.navigator.open(Screen.FeedPage(extensionId, category.title, it)) } }
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(category: Shelf.Category, onClick: () -> Unit) {
    val color = category.backgroundColor?.let(::parseHex) ?: MaterialTheme.colorScheme.secondaryContainer
    Surface(color = color, shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(4.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        Text(category.title, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), fontWeight = FontWeight.SemiBold)
    }
}
