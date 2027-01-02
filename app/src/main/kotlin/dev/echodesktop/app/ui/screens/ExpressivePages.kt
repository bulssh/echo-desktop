package dev.echodesktop.app.ui.screens

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Layout
import dev.echodesktop.app.ui.components.formatDuration
import androidx.compose.runtime.CompositionLocalProvider
import dev.echodesktop.app.ui.BelowBar
import dev.echodesktop.app.ui.LocalPageHeader
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.components.stationName
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.LIBRARY_PAGES
import dev.echodesktop.app.ui.Navigator
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.Screen
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.ui.components.kindShape
import dev.echodesktop.app.ui.m3.MorphButton
import dev.echodesktop.app.ui.m3.MorphIconButton
import dev.echodesktop.app.ui.m3.PlayPauseIcon
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.buttonPadding
import dev.echodesktop.core.playback.PlayerController

// Parts of pages that only the Material 3 look has.

/** Large block at the top of the home page: the queue, where it was left. */
@Composable
internal fun ResumeHero(player: PlayerController, onOpen: () -> Unit) {
    if (!IS_DESKTOP) return PhoneHero(player, onOpen)
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.shown ?: return Spacer(Modifier.height(20.dp))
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
                Cover(track.shownCover(), height, shape = Shapes3.Cookie9, name = track.stationName)
            }
            Column(
                Modifier.align(Alignment.CenterStart).padding(start = if (tight) 20.dp else 36.dp, end = 16.dp)
                    .widthIn(max = if (room > 420.dp) (room - height * 1.25f).coerceAtLeast(180.dp) else room),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(tr("Resume where you left off"), style = MaterialTheme.typography.titleSmall, color = colors.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.title, style = if (tight) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displayMedium, color = colors.onPrimaryContainer,
                    maxLines = if (tight) 1 else 2, overflow = TextOverflow.Ellipsis)
                // A radio has no artist.
                Text(listOfNotNull(state.byline?.ifBlank { null }, "${state.index + 1} / ${state.items.size}").joinToString(" · "), color = colors.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** On a phone: the title on two lines, one button, and the cover beside them. */
@Composable
private fun PhoneHero(player: PlayerController, onOpen: () -> Unit) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.shown ?: return
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 8.dp, bottom = 16.dp).widthIn(max = 560.dp).clip(RoundedCornerShape(32.dp)).background(colors.primaryContainer)
            .clickable(onClickLabel = tr("Full screen"), onClick = onOpen).padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Resume"), style = MaterialTheme.typography.titleSmall, color = colors.onPrimaryContainer, maxLines = 1)
            Text(track.title, style = MaterialTheme.typography.titleLarge, color = colors.onPrimaryContainer, maxLines = 3, overflow = TextOverflow.Ellipsis)
            state.byline?.ifBlank { null }?.let { Text(it, color = colors.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val label = tr(if (engine.isPaused) "Resume" else "Pause")
            MorphButton(player::togglePlay, label, Modifier.padding(top = 10.dp), 48.dp, square = !engine.isPaused, container = colors.onPrimaryContainer, content = colors.primaryContainer, tooltip = false) {
                Row(Modifier.buttonPadding(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayPauseIcon(engine.isPaused, Modifier.size(24.dp))
                    Text(if (state.isStation) label else formatDuration(state.positionMs(engine)), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                }
            }
        }
        Cover(track.shownCover(), 128.dp, shape = Shapes3.Cookie9, name = track.stationName)
    }
}

/** Button of an album or playlist page: the main one with its name, the others as round icons. */
@Composable
internal fun PageAction(icon: ImageVector, label: String, enabled: Boolean = true, main: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val size = if (IS_DESKTOP) 56.dp else 48.dp
    if (!main) return MorphIconButton(icon, label, size, enabled = enabled, onClick = onClick)
    MorphButton(onClick, label, height = size, square = true, enabled = enabled, container = colors.primary, content = colors.onPrimary, tooltip = false) {
        Row(
            if (IS_DESKTOP) Modifier.buttonPadding() else Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (IS_DESKTOP) 10.dp else 6.dp),
        ) {
            Icon(icon, null, Modifier.size(if (IS_DESKTOP) 24.dp else 20.dp))
            Text(label, style = if (IS_DESKTOP) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = IS_DESKTOP)
        }
    }
}

/**
 * Buttons of an album or playlist page on a phone. The first one takes the room that the round ones leave on their line;
 * when its name does not fit there, it has a line of its own.
 */
@Composable
internal fun PhoneActions(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier.fillMaxWidth()) { parts, limits ->
    val gap = 6.dp.roundToPx()
    val width = limits.maxWidth
    if (parts.isEmpty()) return@Layout layout(width, 0) {}
    val free = Constraints(maxWidth = width)
    val others = parts.drop(1).map { it.measure(free) }
    val left = width - others.sumOf { it.width + gap }
    val beside = left >= parts[0].maxIntrinsicWidth(Constraints.Infinity)
    val main = parts[0].measure(if (beside) Constraints(minWidth = left, maxWidth = left) else Constraints(minWidth = width, maxWidth = width))
    val lines = mutableListOf(mutableListOf(main))
    if (!beside) lines += mutableListOf<Placeable>()
    for (one in others) {
        if (lines.last().sumOf { it.width + gap } + one.width > width) lines += mutableListOf<Placeable>()
        lines.last() += one
    }
    val rows = lines.filter { it.isNotEmpty() }
    layout(width, rows.sumOf { row -> row.maxOf { it.height } } + gap * (rows.size - 1)) {
        var y = 0
        for (row in rows) {
            var x = (width - row.sumOf { it.width } - gap * (row.size - 1)) / 2
            for (one in row) { one.placeRelative(x, y); x += one.width + gap }
            y += row.maxOf { it.height } + gap
        }
    }
}

/** Library, music on this computer and downloads: three tabs of one page. */
@Composable
internal fun LibraryTabs(navigator: Navigator, screen: Screen, onNewPlaylist: (() -> Unit)?, content: @Composable () -> Unit) {
    if (screen !in LIBRARY_PAGES) return content()
    val tabs = @Composable { LibraryTitle(navigator, screen, onNewPlaylist) }
    if (IS_DESKTOP) return Column(Modifier.fillMaxSize()) {
        tabs()
        Box(Modifier.weight(1f)) { content() }
    }
    // The list of the library takes the tabs with it when it scrolls under the bar; the other two pages have buttons that stay.
    if (screen == Screen.Library) return CompositionLocalProvider(LocalPageHeader provides tabs, content = content)
    BelowBar {
        Column(Modifier.fillMaxSize()) {
            tabs()
            Box(Modifier.weight(1f)) { content() }
        }
    }
}

@Composable
private fun LibraryTitle(navigator: Navigator, screen: Screen, onNewPlaylist: (() -> Unit)?) = Column {
        PageTitle(tr("Library"))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalAlignment = Alignment.CenterVertically) {
            for ((page, label) in listOf(Screen.Library to "All", Screen.Offline to "Available offline", Screen.Downloads to "Downloads in progress")) {
                ChoiceChip(page == screen, { navigator.root(page) }, { Text(tr(label), maxLines = 1) })
            }
            // The menu only has this button once unfolded.
            if (screen == Screen.Library && onNewPlaylist != null) SecondaryButton(onNewPlaylist) { Text(tr("+ New playlist"), maxLines = 1) }
        }
}

/** Shape of the picture of a page. */
internal fun pageCoverShape(item: EchoMediaItem) = kindShape(item, RoundedCornerShape(36.dp))
