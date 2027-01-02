package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.app.ui.components.menuItems
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.echodesktop.app.AppInfo
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.ui.m3.Look

/** Search typed in the top bar, shared with the search page. One per window. */
object SearchModel {
    /** Text of the top bar field. */
    val input = TextFieldState()
    var query: String
        get() = input.text.toString()
        set(value) { input.setTextAndPlaceCursorAtEnd(value) }
    private val submitted = mutableStateMapOf<String, String>()

    /** Last search run, on any source. */
    var lastSubmitted: String? = null
        private set

    /** Incremented to ask the top bar field for the keyboard focus (Ctrl+K, Ctrl+F). */
    var focusRequests by mutableIntStateOf(0)
        private set

    fun submitted(extensionId: String): String? = submitted[extensionId]

    fun submit(extensionId: String, text: String) {
        val q = text.trim().take(500)
        if (q.isEmpty()) return
        query = q
        submitted[extensionId] = q
        lastSubmitted = q
        Telemetry.event("search.submitted") {
            this["query"] = q; this["characters"] = q.length; this["words"] = q.split(Regex("\\s+")).size; this["source"] = extensionId
        }
    }

    /**
     * Query to show on [extensionId]: after a switch of source, the search last run elsewhere is
     * run again here, so the page never shows this source's old results under another query.
     */
    fun syncTo(extensionId: String) {
        val last = lastSubmitted ?: return
        if (query.trim() == last && submitted[extensionId] != last) submitted[extensionId] = last
    }

    /** The field was emptied: the page goes back to what it shows before a search. */
    fun forgetResults() {
        submitted.clear()
        lastSubmitted = null
    }

    /** Puts the cursor in the field. On a phone only a touch on the field does it, because it opens the keyboard. */
    fun requestFocus() { if (IS_DESKTOP) focusRequests++ }

    /** Incremented by Escape in the field: the search page hides its suggestions. */
    var dismissals by mutableIntStateOf(0)
        private set

    fun dismissSuggestions() { dismissals++ }
}

/** Left column: brand, destinations and the music source in use. */
@Composable
fun Sidebar(
    navigator: Navigator,
    current: MusicExtension?,
    musicList: List<MusicExtension>,
    onSelect: (MusicExtension) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    spinning: Boolean = false,
    developerMode: Boolean = false,
    playlists: List<dev.brahmkshatriya.echo.common.models.Playlist> = emptyList(),
    onOpenPlaylist: (dev.brahmkshatriya.echo.common.models.Playlist) -> Unit = {},
    onNewPlaylist: (() -> Unit)? = null,
    playlistMenu: (dev.brahmkshatriya.echo.common.models.Playlist) -> List<dev.echodesktop.app.ui.components.ItemAction> = { emptyList() },
    waveform: (@Composable () -> Unit)? = null,
    /** Kept by Echo for a source without likes (Material 3). */
    favourites: List<dev.brahmkshatriya.echo.common.models.Track> = emptyList(),
    onPlayFavourite: (Int) -> Unit = {},
    favouriteMenu: (dev.brahmkshatriya.echo.common.models.Track) -> List<dev.echodesktop.app.ui.components.ItemAction> = { emptyList() },
    /** Opens or closes the names and playlists beside the icons (Material 3). */
    onExpand: () -> Unit = {},
) {
    if (Look.material3) {
        return NavigationColumn(
            navigator, current, musicList, onSelect, modifier, expanded = !compact, spinning, developerMode, playlists, onOpenPlaylist, onNewPlaylist, playlistMenu, onExpand,
            favourites, onPlayFavourite, favouriteMenu,
        )
    }
    // Compact mode (narrow windows) keeps only the icons, with their names as tooltips.
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.width(if (compact) 68.dp else 262.dp).fillMaxHeight(),
    ) {
    // Low windows: the whole column scrolls (destinations, playlists and source), nothing is cut off.
    val low = maxHeight < SIDEBAR_SCROLL_HEIGHT
    Column(
        Modifier.fillMaxWidth().let { if (low) it.verticalScroll(rememberScrollState()) else it.fillMaxHeight() }
            .padding(start = if (compact) 10.dp else 14.dp, end = if (compact) 10.dp else 14.dp, top = if (low) 12.dp else 22.dp, bottom = 12.dp),
    ) {
        Row(Modifier.padding(start = if (compact) 8.dp else 12.dp, bottom = if (low) 12.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
            dev.echodesktop.app.ui.components.VinylMark(Modifier.size(28.dp), spinning = spinning)
            if (!compact) {
                Spacer(Modifier.width(12.dp))
                Text(AppInfo.NAME.substringBefore(' '), fontSize = TextSize.Section, fontWeight = FontWeight.Bold)
            }
        }
        NavEntry(navigator, Screen.Home, tr("Home"), LineIcons.Home, compact)
        NavEntry(navigator, Screen.Search, tr("Search"), LineIcons.Search, compact) { SearchModel.requestFocus() }
        SectionLabel(tr("Your music"), compact)
        NavEntry(navigator, Screen.Library, tr("Library"), LineIcons.Heart, compact)
        NavEntry(navigator, Screen.Offline, tr("Available offline"), LineIcons.Check, compact)
        NavEntry(navigator, Screen.Downloads, tr("Downloads in progress"), LineIcons.Download, compact)
        SectionLabel(tr("Application"), compact)
        NavEntry(navigator, Screen.Extensions, tr("Extensions"), LineIcons.Puzzle, compact)
        NavEntry(navigator, Screen.Settings, tr("Settings"), LineIcons.Settings, compact)
        if (developerMode && Telemetry.backend != null) NavEntry(navigator, Screen.Diagnostics, tr("Diagnostics"), LineIcons.Activity, compact)
        // Quick access to the playlists of the current source; the list scrolls on its own.
        Column(if (low) Modifier else Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (playlists.isNotEmpty() || onNewPlaylist != null) {
                if (compact) {
                    SectionLabel("", true)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionLabel(tr("Playlists"), false) }
                        if (onNewPlaylist != null) {
                            RoundButton(LineIcons.Plus, tr("New playlist"), Modifier.padding(top = 14.dp), size = 28.dp, iconSize = 16.dp, onClick = onNewPlaylist)
                        }
                    }
                }
            }
            playlists.forEach { p ->
                // Right click (or the Menu key) opens the playlist's actions.
                androidx.compose.foundation.ContextMenuArea(items = { playlistMenu(p).menuItems() }) {
                    PlaylistEntry(current?.id, p, compact) { onOpenPlaylist(p) }
                }
            }
        }
        if (waveform != null && !compact) Box(Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) { waveform() }
        SourcePicker(current, musicList, onSelect, compact)
    }
    }
}

/** Below this height the sidebar scrolls as a whole instead of squeezing its playlists to nothing. */
private val SIDEBAR_SCROLL_HEIGHT = 600.dp

@Composable
private fun SectionLabel(text: String, compact: Boolean) {
    if (compact) {
        Spacer(Modifier.height(18.dp))
        return
    }
    Text(
        text, fontSize = TextSize.Detail, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 14.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun NavEntry(navigator: Navigator, screen: Screen, label: String, icon: ImageVector, compact: Boolean, onOpened: () -> Unit = {}) {
    val selected = navigator.top == screen
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(Corners.Pill)
            .background(
                when {
                    selected -> colors.selected
                    hovered -> colors.hover
                    else -> Color.Transparent
                },
            )
            .hoverable(interaction)
            .clickable { navigator.root(screen); onOpened() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Icon(icon, if (compact) label else null, Modifier.size(20.dp), tint = if (selected || hovered) colors.onSurface else colors.onSurfaceVariant)
        if (!compact) {
            Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, fontSize = TextSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (selected || hovered) colors.onSurface else colors.onSurfaceVariant)
        }
    }
}

/** Music source in use; a click lists the other enabled music extensions. */
@Composable
private fun SourcePicker(current: MusicExtension?, list: List<MusicExtension>, onSelect: (MusicExtension) -> Unit, compact: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(top = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(Corners.Item).clickable(enabled = list.size > 1) { open = true }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (current != null) {
                Cover(current.metadata.icon, 22.dp, circle = true)
            } else {
                Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
            }
            if (!compact) Column(Modifier.weight(1f)) {
                Text(current?.name ?: tr("Choose an extension"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (current != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error))
                    Text(
                        if (list.size > 1) tr("Music source · change") else tr("Music source"),
                        fontSize = TextSize.Small, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            list.forEach { ext ->
                DropdownMenuItem(
                    text = { MenuText(ext.name) },
                    leadingIcon = { Cover(ext.metadata.icon, 22.dp, circle = true) },
                    trailingIcon = { if (ext.id == current?.id) Icon(LineIcons.Check, null, Modifier.size(16.dp)) },
                    onClick = { open = false; onSelect(ext) },
                )
            }
        }
    }
}

/** The pulse drawn next to the application name. */
@Composable
fun BrandMark(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier) {
        val s = size.minDimension / 32f
        val points = listOf(3f to 16f, 6f to 16f, 9f to 7f, 14f to 25f, 19f to 7f, 23f to 16f, 29f to 16f)
        val path = Path().apply {
            points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * s, y * s) else lineTo(x * s, y * s) }
        }
        drawPath(path, color, style = Stroke(width = 2f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Top bar: history arrows, the search field (Ctrl+K), status chips and the current page's source. */
@Composable
fun TopBar(
    navigator: Navigator,
    current: MusicExtension?,
    onRefresh: () -> Unit,
    onMenu: (() -> Unit)? = null,
    status: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    if (Look.material3) return ExpressiveTopBar(navigator, current, onMenu, status, trailing)
    val colors = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val twoRows = maxWidth < TOPBAR_TWO_ROWS_WIDTH
    val roomy = maxWidth >= TOPBAR_ROOMY_WIDTH
    // The search field keeps a usable width; the status chips give way (clipped) if anything has to.
    val searchWidth = (maxWidth * 0.4f).coerceIn(200.dp, 420.dp)
    if (twoRows) {
        // Very narrow windows: buttons and status on the first line, the search field on its own line below.
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                onMenu?.let { HistoryButton(LineIcons.Menu, tr("Menu"), true, it) }
                HistoryButton(LineIcons.Left, tr("Back (Alt+Left)"), navigator.canGoBack) { navigator.back() }
                HistoryButton(LineIcons.Right, tr("Forward (Alt+Right)"), true) { navigator.forward() }
                HistoryButton(LineIcons.Refresh, tr("Refresh (F5)"), true, onRefresh)
                Box(Modifier.weight(1f).clipToBounds(), contentAlignment = Alignment.CenterEnd) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { status() }
                }
                trailing()
            }
            SearchField(navigator, current, Modifier.fillMaxWidth())
        }
        return@BoxWithConstraints
    }
    Row(
        Modifier.fillMaxWidth().height(62.dp).padding(horizontal = if (roomy) 26.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        onMenu?.let { HistoryButton(LineIcons.Menu, tr("Menu"), true, it) }
        HistoryButton(LineIcons.Left, tr("Back (Alt+Left)"), navigator.canGoBack) { navigator.back() }
        HistoryButton(LineIcons.Right, tr("Forward (Alt+Right)"), true) { navigator.forward() }
        HistoryButton(LineIcons.Refresh, tr("Refresh (F5)"), true, onRefresh)
        Spacer(Modifier.width(4.dp))
        SearchField(navigator, current, Modifier.width(searchWidth))
        Box(Modifier.weight(1f).clipToBounds(), contentAlignment = Alignment.CenterEnd) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Resource monitor and energy saver badge, just left of the source.
        status()
        // The source is also in the sidebar: its chip only shows when there is room.
        if (current != null && roomy) {
            Row(
                Modifier.clip(Corners.Pill).background(colors.pane)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Cover(current.metadata.icon, 14.dp, circle = true)
                Text(current.name, fontSize = TextSize.Small, color = colors.onSurfaceVariant, maxLines = 1)
            }
        }
        }
        }
        trailing()
    }
    }
}

/** Below this width the top bar uses two lines (buttons, then search). */
private val TOPBAR_TWO_ROWS_WIDTH = 700.dp

/** From this width the top bar has its full padding and the source chip. */
private val TOPBAR_ROOMY_WIDTH = 900.dp

@Composable
private fun HistoryButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    RoundButton(icon, label, enabled = enabled, onClick = onClick)
}

@Composable
internal fun SearchField(navigator: Navigator, current: MusicExtension?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(SearchModel.focusRequests) { if (SearchModel.focusRequests > 0) runCatching { focus.requestFocus() } }
    // On a phone, a search that is run gives its place back to the results: the keyboard closes and stays closed.
    val focusManager = LocalFocusManager.current
    val shown = current?.let { SearchModel.submitted(it.id) }
    if (!IS_DESKTOP) LaunchedEffect(shown) { if (shown != null) focusManager.clearFocus() }
    // Typing opens the search page, where suggestions appear.
    LaunchedEffect(Unit) {
        snapshotFlow { SearchModel.input.text.toString() }.drop(1).collect { text ->
            if (text.isNotEmpty() && navigator.top != Screen.Search) navigator.root(Screen.Search)
            if (text.isEmpty()) SearchModel.forgetResults()
        }
    }
    fun submit() {
        val id = current?.id ?: return
        SearchModel.submit(id, SearchModel.query)
        if (!IS_DESKTOP) focusManager.clearFocus()
        if (navigator.top != Screen.Search) navigator.root(Screen.Search)
    }
    Row(
        modifier.height(if (Look.material3) 52.dp else 40.dp).clip(Corners.Pill)
            .background(
                if (Look.material3) (if (focused) colors.surfaceContainerHighest else colors.surfaceContainerHigh)
                else if (focused) colors.selected else colors.hover,
            )
            .padding(horizontal = if (Look.material3) 20.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(LineIcons.Search, null, Modifier.size(if (Look.material3) 24.dp else 19.dp), tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (SearchModel.query.isEmpty()) {
                Text(
                    if (current != null) tr("Tracks, artists, albums…") else tr("Choose an extension"),
                    color = colors.onSurfaceVariant, fontSize = TextSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                state = SearchModel.input,
                lineLimits = TextFieldLineLimits.SingleLine,
                inputTransformation = InputTransformation.maxLengthTrim(500),
                textStyle = TextStyle(color = colors.onSurface, fontSize = TextSize.Body, fontFamily = MaterialTheme.typography.bodyMedium.fontFamily, platformStyle = SharpText),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { submit() },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEventEnter { submit() },
            )
        }
        if (SearchModel.query.isNotEmpty()) {
            Icon(
                LineIcons.Close, tr("Clear"),
                Modifier.size(16.dp).clip(CircleShape).clickable { SearchModel.query = "" },
                tint = colors.onSurfaceVariant,
            )
        }
        if (IS_DESKTOP) Text("Ctrl K", fontSize = TextSize.Small, color = colors.onSurfaceVariant, maxLines = 1)
    }
}

/** Runs [action] when Enter is pressed in a field (desktop fields ignore the IME action). */
private fun Modifier.onPreviewKeyEventEnter(action: () -> Unit): Modifier =
    onPreviewKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) {
            action(); true
        } else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
            SearchModel.dismissSuggestions(); false
        } else {
            false
        }
    }

/** Avatar of the account in use for the current source; a click opens its accounts. */
@Composable
fun AccountBadge(container: dev.echodesktop.app.AppContainer, current: MusicExtension?, navigator: Navigator) {
    if (current == null) return
    val type = current.metadata.type
    val currentUsers by container.users.currentUsers.collectAsState(emptyMap())
    val userId = currentUsers[type to current.id]
    var user by remember { mutableStateOf<dev.brahmkshatriya.echo.common.models.User?>(null) }
    LaunchedEffect(current.id, userId) {
        user = if (userId == null) null else runCatching { container.users.users(type, current.id) }.getOrNull()?.find { it.id == userId }
    }
    val colors = MaterialTheme.colorScheme
    val label = user?.name ?: tr("Log in")
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(if (user?.cover != null) colors.selected else Color.Transparent)
            .clickable(onClickLabel = label) { navigator.open(Screen.Login(type, current.id)) },
        contentAlignment = Alignment.Center,
    ) {
        val u = user
        when {
            u?.cover != null -> Cover(u.cover, 32.dp, circle = true)
            u != null -> Text(u.name.take(1).uppercase(), fontSize = TextSize.Detail, fontWeight = FontWeight.SemiBold)
            else -> Icon(LineIcons.User, label, Modifier.size(20.dp), tint = colors.onSurface)
        }
    }
}

@Composable
internal fun PlaylistEntry(extensionId: String?, playlist: dev.brahmkshatriya.echo.common.models.Playlist, compact: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(Corners.Item)
            .background(if (hovered) colors.hover else Color.Transparent)
            .hoverable(interaction).clickable(onClick = onClick).padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(Modifier.size(34.dp).clip(Corners.Item).background(colors.pane), contentAlignment = Alignment.Center) {
            val cover = dev.echodesktop.app.ui.components.PlaylistCovers.coverOf(extensionId, playlist, small = true)
            if (cover != null) Cover(cover, 34.dp, shape = Corners.Item)
            else Icon(LineIcons.Music, if (compact) playlist.title else null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
        if (!compact) {
            Column(Modifier.weight(1f)) {
                Text(playlist.title, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                playlist.trackCount?.let {
                    Text(trCount(it, "{} track", "{} tracks"), fontSize = TextSize.Small, color = colors.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}
