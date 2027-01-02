package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.LocalPageHeader
import dev.echodesktop.app.ui.listRoom
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.RowMargin
import dev.echodesktop.app.ui.SharpText
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.MediaCard
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.SectionTitle
import dev.echodesktop.app.ui.components.Spinner
import dev.echodesktop.app.ui.components.TrackRow
import dev.echodesktop.app.ui.components.isStation
import dev.echodesktop.app.ui.hover
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.selected
import dev.echodesktop.core.library.ShelfFilter
import kotlinx.coroutines.delay

// Sources without likes of their own (radio stations above all): Echo keeps their favourites, and
// their long lists can be searched from the page itself.

/** What Echo keeps for a source. [tracks] is null when the source has likes of its own. */
class OwnFavourites(val tracks: List<Track>?, val hasLibrary: Boolean = true) {
    private val ids = tracks?.mapTo(HashSet()) { it.id }

    /** Null when Echo keeps no favourites here: no heart to show. */
    fun holds(track: Track): Boolean? = ids?.contains(track.id)
}

/** Null until it is known. */
@Composable
fun rememberOwnFavourites(extensionId: String?, actions: AppActions): OwnFavourites? {
    var own by remember(extensionId, actions) { mutableStateOf(actions.lastFavourites[extensionId]) }
    LaunchedEffect(extensionId, actions) { if (extensionId != null) actions.followFavourites(extensionId) { own = it; actions.lastFavourites[extensionId] = it } }
    return own
}

/** Text typed in the field of a page, and what the whole source has for it. */
class PageSearch {
    val input = TextFieldState()
    var query: String
        get() = input.text.toString()
        set(value) { input.setTextAndPlaceCursorAtEnd(value) }
    var found by mutableStateOf<List<Shelf>>(emptyList())
    var searching by mutableStateOf(false)
    var error by mutableStateOf<Throwable?>(null)

    val active: Boolean get() = query.isNotBlank()

    /** [shelves] of the page that match, then what was found elsewhere in the source. */
    fun results(shelves: List<Shelf>): List<Shelf> {
        if (!active) return shelves
        val here = ShelfFilter(query).apply(shelves)
        val tracks = ShelfFilter.tracks(here).flatMapTo(HashSet()) { track -> listOf(track.id) + track.stationAddresses() }
        val categories = here.flatMap { if (it is Shelf.Lists.Categories) it.list else listOfNotNull(it as? Shelf.Category) }.mapTo(HashSet()) { it.id }
        return here + found.mapNotNull { shelf ->
            when (shelf) {
                is Shelf.Lists.Tracks -> shelf.copy(list = shelf.list.filter { it.id !in tracks && it.stationAddresses().none(tracks::contains) }).takeIf { it.list.isNotEmpty() }
                is Shelf.Lists.Categories -> shelf.copy(list = shelf.list.filter { it.id !in categories }).takeIf { it.list.isNotEmpty() }
                else -> shelf
            }
        }
    }
}

/** A station can go by another of its entries elsewhere. */
private fun Track.stationAddresses() = if (isStation) servers.map { it.id } else emptyList()

/** Looks in the whole source for what is typed in [search]. */
@Composable
fun SearchWhileTyping(search: PageSearch, extensionId: String, enabled: Boolean, actions: AppActions) {
    val query = search.query.trim()
    LaunchedEffect(search, enabled, query) {
        search.error = null
        search.searching = enabled && query.length >= 2
        if (!search.searching) { search.found = emptyList(); return@LaunchedEffect }
        delay(400) // Not one request per letter.
        actions.searchWhole(extensionId, query).onSuccess { search.found = it }.onFailure { search.found = emptyList(); search.error = it }
        search.searching = false
    }
}

/** Search field of a page, in the shape of the one of the top bar. */
@Composable
fun PageSearchField(search: PageSearch, source: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.widthIn(max = 720.dp).fillMaxWidth().height(if (Look.material3) 56.dp else 40.dp).clip(Corners.Pill)
            .background(
                if (Look.material3) (if (focused) colors.surfaceContainerHighest else colors.surfaceContainerHigh)
                else if (focused) colors.selected else colors.hover,
            )
            .padding(start = if (Look.material3) 20.dp else 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(LineIcons.Search, null, Modifier.size(if (Look.material3) 24.dp else 19.dp), tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (search.query.isEmpty()) {
                Text(tr("Search in {}", source), color = colors.onSurfaceVariant, fontSize = TextSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                state = search.input, lineLimits = TextFieldLineLimits.SingleLine, inputTransformation = InputTransformation.maxLengthTrim(200),
                textStyle = TextStyle(color = colors.onSurface, fontSize = TextSize.Body, fontFamily = MaterialTheme.typography.bodyMedium.fontFamily, platformStyle = SharpText),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent { e ->
                    val clears = e.type == KeyEventType.KeyDown && e.key == Key.Escape && search.query.isNotEmpty()
                    if (clears) search.query = ""
                    clears
                },
            )
        }
        if (search.searching) Spinner(tag = "page-search", size = 20.dp)
        if (search.query.isNotEmpty()) RoundButton(LineIcons.Close, tr("Clear"), size = if (Look.material3) 40.dp else 28.dp, iconSize = 18.dp) { search.query = "" }
    }
}

/** Favourites side by side at the top of the home page; one click plays, and "next" goes to the following one. */
@Composable
fun FavouritesRow(tracks: List<Track>, extensionId: String, actions: AppActions) = Column {
    SectionTitle(tr("Favourites"))
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(if (Look.material3) 12.dp else 18.dp)) {
        itemsIndexed(tracks, key = { _, track -> track.id }) { place, track ->
            val play = { actions.playTracks(extensionId, tracks, place, null) }
            MediaCard(track, onClick = play, actions = remember(track) { actions.actionsFor(extensionId, track) }, width = 132.dp, place = place, extensionId = extensionId, onPlay = play)
        }
    }
}

/** Library of a source that has none: the favourites kept by Echo. */
@Composable
fun FavouritesPage(tracks: List<Track>, extensionId: String, actions: AppActions, currentTrackId: String?, header: @Composable () -> Unit) {
    val above = LocalPageHeader.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listRoom(24.dp)) {
        if (above != null) item("above") { above() }
        item("header") { header() }
        item("title") { SectionTitle(tr("Favourites")) }
        if (tracks.isEmpty()) item("empty") {
            Text(tr("Click the heart of a title to find it here."), Modifier.padding(horizontal = PageMargin), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(tracks, key = { _, track -> "track-${track.id}" }) { i, track ->
            TrackRow(
                track, i, track.id == currentTrackId, onClick = { actions.playTracks(extensionId, tracks, i, null) },
                actions = remember(track) { actions.actionsFor(extensionId, track) }, modifier = Modifier.padding(horizontal = RowMargin), last = i == tracks.lastIndex,
                favourite = true, onFavourite = { actions.setFavourite(extensionId, track, false) },
            )
        }
    }
}
