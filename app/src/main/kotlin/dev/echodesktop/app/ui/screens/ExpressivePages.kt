package dev.echodesktop.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.LIBRARY_PAGES
import dev.echodesktop.app.ui.Navigator
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.Screen
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.artistShape
import dev.echodesktop.app.ui.components.menuItems
import dev.echodesktop.app.ui.m3.MorphButton
import dev.echodesktop.app.ui.m3.MorphIconButton
import dev.echodesktop.app.ui.m3.PlayPauseIcon
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.app.ui.m3.buttonPadding
import dev.echodesktop.core.playback.PlayerController

// Parts of pages that only the Material 3 look has.

/** Large block at the top of the home page: the queue, where it was left. */
@Composable
internal fun ResumeHero(player: PlayerController, onOpen: () -> Unit) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.loadedTrack ?: state.current?.track ?: return
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = 20.dp, bottom = 8.dp)) {
        val room = maxWidth
        val tight = room < 560.dp
        val height = if (tight) 196.dp else 264.dp
        Box(
            Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(if (tight) 28.dp else 40.dp)).background(colors.primaryContainer)
                .clickable(onClickLabel = tr("Full-screen player (F11)"), onClick = onOpen),
        ) {
            // The cover hangs over the edge of the block.
            if (room > 420.dp) Box(Modifier.align(Alignment.CenterEnd).offset(x = if (tight) 40.dp else (-26).dp).size(height * 1.25f), contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize().clip(Shapes3.Cookie12).background(colors.tertiaryContainer))
                Cover(track.cover, height, shape = Shapes3.Cookie9)
            }
            Column(
                Modifier.align(Alignment.CenterStart).padding(start = if (tight) 20.dp else 36.dp, end = 16.dp)
                    .widthIn(max = if (room > 420.dp) (room - height * 1.25f).coerceAtLeast(180.dp) else room),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(tr("Resume where you left off"), style = MaterialTheme.typography.titleSmall, color = colors.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.title, style = if (tight) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displayMedium, color = colors.onPrimaryContainer,
                    maxLines = if (tight) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(track.artists.joinToString(", ") { it.name } + " · ${state.index + 1} / ${state.items.size}", color = colors.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val size = if (tight) 44.dp else 56.dp
                    val label = tr(if (engine.isPaused) "Resume" else "Pause")
                    MorphButton(player::togglePlay, label, height = size, square = !engine.isPaused, container = colors.onPrimaryContainer, content = colors.primaryContainer, tooltip = false) {
                        Row(Modifier.buttonPadding(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PlayPauseIcon(engine.isPaused, Modifier.size(24.dp))
                            Text(label, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    MorphIconButton(LineIcons.Shuffle, tr("Shuffle"), size, square = state.shuffle, container = colors.primary, content = colors.onPrimary) { player.setShuffle(!state.shuffle) }
                }
            }
        }
    }
}

/** Wide cards with the name over the cover. A card cut by the edge of the page narrows instead, and keeps its round corners. */
@Composable
internal fun WideCards(list: List<EchoMediaItem>, extensionId: String, actions: AppActions, rowState: LazyListState = rememberLazyListState()) =
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = ((maxWidth - PageMargin * 2) / 3.3f).coerceIn(200.dp, 340.dp)
        LazyRow(state = rowState, contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(list) { i, item ->
                val itemActions = remember(item) { actions.actionsFor(extensionId, item) }
                ContextMenuArea(items = { itemActions.menuItems() }) {
                    WideCard(item, Modifier.width(width).height(width * 0.667f).cutRound(rowState, i), onPlay = {
                        if (item is Track) actions.playTracks(extensionId, listOf(item), 0, null) else actions.playItem(extensionId, item)
                    }) { actions.open(extensionId, item) }
                }
            }
        }
    }

@Composable
private fun WideCard(item: EchoMediaItem, modifier: Modifier, onPlay: () -> Unit, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val zoom by animateFloatAsState(if (hovered) 1.05f else 1f, Springs.slow())
    BoxWithConstraints(modifier.hoverable(interaction).clickable(onClick = onOpen), contentAlignment = Alignment.Center) {
        Cover(item.cover, maxOf(maxWidth, maxHeight), Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom }, shape = RoundedCornerShape(0.dp))
        Column(
            Modifier.align(Alignment.BottomStart).padding(12.dp).clip(Corners.Item).background(colors.surfaceContainer).padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.subtitleWithE?.let { Text(it, fontSize = TextSize.Detail, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (hovered) Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
            MorphIconButton(LineIcons.Play, tr("Play"), 48.dp, container = colors.primary, content = colors.onPrimary, onClick = onPlay)
        }
    }
}

/** Rounds the visible part of a card, also where the edge of its row cuts it. */
private fun Modifier.cutRound(row: LazyListState, index: Int) = drawWithContent {
    val at = row.layoutInfo.visibleItemsInfo.find { it.index == index }?.offset ?: 0
    val margin = 12.dp.toPx()
    val from = (row.layoutInfo.viewportStartOffset + margin - at).coerceIn(0f, size.width)
    val to = (row.layoutInfo.viewportEndOffset - margin - at).coerceIn(from, size.width)
    if (to - from < 1f) return@drawWithContent
    val corner = CornerRadius(28.dp.toPx().coerceAtMost((to - from) / 2))
    clipPath(Path().apply { addRoundRect(RoundRect(from, 0f, to, size.height, corner)) }) { this@drawWithContent.drawContent() }
}

/** Button of an album or playlist page: the main one with its name, the others as round icons. */
@Composable
internal fun PageAction(icon: ImageVector, label: String, enabled: Boolean = true, main: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (!main) return MorphIconButton(icon, label, enabled = enabled, onClick = onClick)
    MorphButton(onClick, label, height = 56.dp, square = true, enabled = enabled, container = colors.primary, content = colors.onPrimary, tooltip = false) {
        Row(Modifier.buttonPadding(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(24.dp))
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Library, music on this computer and downloads: three tabs of one page. */
@Composable
internal fun LibraryTabs(navigator: Navigator, screen: Screen, content: @Composable () -> Unit) {
    if (screen !in LIBRARY_PAGES) return content()
    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Library"))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
            for ((page, label) in listOf(Screen.Library to "All", Screen.Offline to "Available offline", Screen.Downloads to "Downloads in progress")) {
                ChoiceChip(page == screen, { navigator.root(page) }, { Text(tr(label), maxLines = 1) })
            }
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** Shape of the picture of a page. */
internal fun pageCoverShape(item: EchoMediaItem) = if (item is Artist) artistShape(item) else RoundedCornerShape(36.dp)
