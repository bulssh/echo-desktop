package dev.echodesktop.app.ui

import dev.echodesktop.core.telemetry.Telemetry
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.platform.IS_DESKTOP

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
    /** Kept by Echo for a source without likes (Material 3). */
    favourites: List<dev.brahmkshatriya.echo.common.models.Track> = emptyList(),
    onPlayFavourite: (Int) -> Unit = {},
    favouriteMenu: (dev.brahmkshatriya.echo.common.models.Track) -> List<dev.echodesktop.app.ui.components.ItemAction> = { emptyList() },
    /** Opens or closes the names and playlists beside the icons (Material 3). */
    onExpand: () -> Unit = {},
) {
    NavigationColumn(
        navigator, current, musicList, onSelect, modifier, expanded = !compact, spinning, developerMode, playlists, onOpenPlaylist, onNewPlaylist, playlistMenu, onExpand,
        favourites, onPlayFavourite, favouriteMenu,
    )
}

/** Top bar: history arrows, the search field (Ctrl+K), status chips and the current page's source. */
@Composable
fun TopBar(
    navigator: Navigator,
    current: MusicExtension?,
    onMenu: (() -> Unit)? = null,
    status: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    ExpressiveTopBar(navigator, current, onMenu, status, trailing)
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
        modifier.height(52.dp).clip(Corners.Pill)
            .background(
                (if (focused) colors.surfaceContainerHighest else colors.surfaceContainerHigh),
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(LineIcons.Search, null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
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
