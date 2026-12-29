package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.components.shownCover
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.AppInfo
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.ItemAction
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.menuItems
import dev.echodesktop.app.ui.m3.FlowerLogo
import dev.echodesktop.app.ui.m3.ServiceBadge
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.core.telemetry.Telemetry

// Frame of the window in the Material 3 look: a slim column of destinations, a search bar, and the
// page in a rounded pane.

/** Rounded pane that holds a page, over the colour of the window. */
val PageShape = RoundedCornerShape(36.dp)

internal val RAIL_WIDTH = 96.dp
internal val RAIL_EXPANDED_WIDTH = 248.dp

private data class Destination(val screen: Screen, val label: String, val icon: ImageVector, val filled: ImageVector, val holds: Set<Screen> = setOf(screen))

@Composable
internal fun NavigationColumn(
    navigator: Navigator, current: MusicExtension?, musicList: List<MusicExtension>, onSelect: (MusicExtension) -> Unit, modifier: Modifier,
    expanded: Boolean, playing: Boolean, developerMode: Boolean, playlists: List<Playlist>, onOpenPlaylist: (Playlist) -> Unit,
    onNewPlaylist: (() -> Unit)?, playlistMenu: (Playlist) -> List<ItemAction>, onExpand: () -> Unit,
    favourites: List<Track>, onPlayFavourite: (Int) -> Unit, favouriteMenu: (Track) -> List<ItemAction>,
) {
    val width by animateDpAsState(if (expanded) RAIL_EXPANDED_WIDTH else RAIL_WIDTH, Springs.default())
    val filled = remember { listOf("m3-home", "m3-search", "m3-library", "m3-extension", "m3-settings").map { LineIcons.symbol(it) } }
    val destinations = listOf(
        Destination(Screen.Home, tr("Home"), LineIcons.Home, filled[0]),
        Destination(Screen.Search, tr("Search"), LineIcons.Search, filled[1]),
        Destination(Screen.Library, tr("Library"), LineIcons.Library, filled[2], LIBRARY_PAGES),
        Destination(Screen.Extensions, tr("Extensions"), LineIcons.Puzzle, filled[3]),
        Destination(Screen.Settings, tr("Settings"), LineIcons.Settings, filled[4]),
    ) + if (developerMode && Telemetry.backend != null) listOf(Destination(Screen.Diagnostics, tr("Diagnostics"), LineIcons.Activity, LineIcons.Activity)) else emptyList()
    BoxWithConstraints(modifier.width(width).fillMaxHeight().clipToBounds()) {
        // Low windows: the whole column scrolls instead of squeezing its end to nothing.
        val low = maxHeight < 660.dp
        Column(
            Modifier.fillMaxWidth().let { if (low) it.verticalScroll(rememberScrollState()) else it.fillMaxHeight() }.padding(top = 4.dp, bottom = 8.dp),
            horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally,
        ) {
            Row(Modifier.padding(start = if (expanded) 12.dp else 0.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowerLogo(playing, if (low) 56.dp else 72.dp)
                if (expanded) Text(AppInfo.NAME.substringBefore(' '), style = MaterialTheme.typography.titleLarge)
            }
            RoundButton(
                if (expanded) Signs.MenuOpen else LineIcons.Menu, tr("Menu"), Modifier.padding(start = if (expanded) 24.dp else 0.dp), size = 48.dp, iconSize = 24.dp, onClick = onExpand,
            )
            Spacer(Modifier.height(if (low) 4.dp else 8.dp))
            destinations.forEach { d ->
                val selected = navigator.top in d.holds
                val open = { navigator.root(d.screen); if (d.screen == Screen.Search) SearchModel.requestFocus() }
                if (expanded) WideItem(d, selected, open) else SlimItem(d, selected, open)
            }
            Column(
                (if (low) Modifier else Modifier.weight(1f).verticalScroll(rememberScrollState())).padding(horizontal = 16.dp),
            ) {
                if (expanded && favourites.isNotEmpty()) {
                    Text(
                        tr("Favourites"), Modifier.padding(start = 16.dp, top = 24.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    favourites.forEachIndexed { i, track ->
                        ContextMenuArea(items = { favouriteMenu(track).menuItems() }) { FavouriteEntry(track) { onPlayFavourite(i) } }
                    }
                }
                if (expanded && (playlists.isNotEmpty() || onNewPlaylist != null)) {
                    Row(Modifier.padding(start = 16.dp, top = 24.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Playlists"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (onNewPlaylist != null) RoundButton(LineIcons.Plus, tr("New playlist"), onClick = onNewPlaylist)
                    }
                    playlists.forEach { p ->
                        ContextMenuArea(items = { playlistMenu(p).menuItems() }) { PlaylistEntry(current?.id, p, false) { onOpenPlaylist(p) } }
                    }
                }
            }
            SourceBadge(current, musicList, onSelect, expanded)
        }
    }
}

/** A favourite in the menu: one click plays it. */
@Composable
private fun FavouriteEntry(track: Track, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(Corners.Item)
            .background(if (hovered) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
            .hoverable(interaction).clickable(onClickLabel = tr("Play"), onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Cover(track.shownCover(), 34.dp, shape = Corners.Item)
        Text(track.title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pages reached from the tabs of the library. */
internal val LIBRARY_PAGES = setOf(Screen.Library, Screen.Offline, Screen.Downloads)

/** Icon in a pill, its name below. */
@Composable
private fun SlimItem(d: Destination, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    // The pill grows from its middle when the page opens.
    val shown by animateFloatAsState(if (selected) 1f else 0f, Springs.fast())
    val squeeze by animateFloatAsState(if (pressed) 0.9f else 1f, Springs.fast())
    Column(
        Modifier.fillMaxWidth().hoverable(interaction).selectable(selected, interaction, null, role = Role.Tab, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(56.dp, 32.dp).graphicsLayer { scaleX = squeeze; scaleY = squeeze }, contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().clip(Corners.Pill).background(if (hovered && !selected) colors.surfaceContainerHighest else Color.Transparent))
            Box(Modifier.matchParentSize().graphicsLayer { scaleX = 0.4f + 0.6f * shown; alpha = shown.coerceIn(0f, 1f) }.clip(Corners.Pill).background(colors.secondaryContainer))
            Icon(if (selected) d.filled else d.icon, null, Modifier.size(24.dp), tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant)
        }
        Text(
            d.label, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis, color = if (selected) colors.onSurface else colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** Icon and name side by side, in a pill as long as the name. */
@Composable
private fun WideItem(d: Destination, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val back by animateColorAsState(if (selected) colors.secondaryContainer else if (hovered) colors.surfaceContainerHighest else colors.surfaceContainerHighest.copy(alpha = 0f), Springs.effects())
    Row(
        Modifier.padding(start = 16.dp, end = 12.dp, top = 2.dp, bottom = 2.dp).heightIn(min = 50.dp).clip(Corners.Pill).background(back).hoverable(interaction)
            .selectable(selected, interaction, null, role = Role.Tab, onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(if (selected) d.filled else d.icon, null, Modifier.size(24.dp), tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant)
        Text(d.label, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant)
    }
}

/** Music source in use, with its own shape; a click lists the others. */
@Composable
internal fun SourceBadge(current: MusicExtension?, list: List<MusicExtension>, onSelect: (MusicExtension) -> Unit, expanded: Boolean) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val name = current?.name ?: tr("Choose an extension")
    Box(Modifier.padding(horizontal = if (expanded) 16.dp else 4.dp)) {
        val click = Modifier.clip(RoundedCornerShape(24.dp)).clickable(enabled = list.size > 1, onClickLabel = tr("Music source · change")) { open = true }.padding(8.dp)
        val badge = @Composable {
            if (current != null) ServiceBadge(current.name, current.id, 44.dp)
            else Box(Modifier.size(44.dp).clip(Shapes3.Cookie9).background(colors.errorContainer), contentAlignment = Alignment.Center) {
                Icon(LineIcons.Music, null, Modifier.size(20.dp), tint = colors.onErrorContainer)
            }
        }
        if (expanded) {
            Row(click.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                badge()
                Column {
                    Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (list.size > 1) tr("Music source · change") else tr("Music source"), fontSize = TextSize.Small, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Column(click.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                badge()
                Text(name, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            list.forEach { ext ->
                DropdownMenuItem(
                    text = { MenuText(ext.name) },
                    leadingIcon = { ServiceBadge(ext.name, ext.id, 32.dp) },
                    trailingIcon = { if (ext.id == current?.id) Icon(LineIcons.Check, null, Modifier.size(18.dp)) },
                    onClick = { open = false; onSelect(ext) },
                )
            }
        }
    }
}

/** Back (when there is a page to go back to), the search bar, then history, notifications and account. */
@Composable
internal fun ExpressiveTopBar(
    navigator: Navigator, current: MusicExtension?, onMenu: (() -> Unit)?, status: @Composable () -> Unit, trailing: @Composable () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val narrow = maxWidth < 560.dp
    val icons = @Composable {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            status()
            RoundButton(LineIcons.Clock, tr("History"), size = 48.dp, iconSize = 24.dp) { navigator.open(Screen.History) }
            trailing()
        }
    }
    val start = @Composable {
        onMenu?.let { RoundButton(LineIcons.Menu, tr("Menu"), size = 48.dp, iconSize = 24.dp, onClick = it) }
        if (navigator.canGoBack) RoundButton(LineIcons.Left, tr("Back (Alt+Left)"), size = 48.dp, iconSize = 24.dp) { navigator.back() }
    }
    if (narrow) {
        Column(Modifier.fillMaxWidth().padding(start = if (onMenu == null) 0.dp else 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                start()
                Spacer(Modifier.weight(1f))
                icons()
            }
            SearchField(navigator, current, Modifier.fillMaxWidth())
        }
    } else {
        Row(
            Modifier.fillMaxWidth().height(72.dp).padding(start = if (onMenu == null) 0.dp else 12.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            start()
            Box(Modifier.weight(1f)) { SearchField(navigator, current, Modifier.fillMaxWidth().widthIn(max = 560.dp)) }
            icons()
        }
    }
}
