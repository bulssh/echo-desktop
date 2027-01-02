package dev.echodesktop.app.ui.player

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.LocalSongSearch
import dev.echodesktop.app.ui.LocalStationActions
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.EchoField
import dev.echodesktop.app.ui.components.ItemAction
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.app.ui.components.menuItems
import dev.echodesktop.app.ui.components.onDoubleClick
import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.m3.MorphButton
import dev.echodesktop.app.ui.m3.MorphIconButton
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.TransportGroup
import dev.echodesktop.app.ui.m3.drawLiveWave
import dev.echodesktop.app.ui.m3.rememberWave
import dev.echodesktop.app.ui.screens.heardActions
import dev.echodesktop.app.ui.screens.heardTime
import dev.echodesktop.app.ui.screens.rememberOwnFavourites
import dev.echodesktop.core.playback.AdBreak
import dev.echodesktop.core.playback.HeardSong
import dev.echodesktop.core.playback.HeardSongs.Companion.isSameAs
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.PlayerUiState
import dev.echodesktop.core.playback.QueueItem
import dev.echodesktop.core.playback.SleepClock

// Player of the Material 3 look while a radio station plays. A station has no length, no position and no end:
// a line that says "live" takes the place of the progress, the favourites and the sleep timer the one of
// shuffle and repeat, and the queue becomes a set of stations to switch between.

/** What the panel shows next to a station. */
internal enum class StationTab(val label: String) { Heard("Songs heard"), Stations("Stations"), Subtitles("Subtitles") }

/** The tab that was chosen, kept from one station to the next. */
internal var stationTab by mutableStateOf(StationTab.Heard)

/** Logo of a station: never cut by a shape, since its name is often written up to the edges. */
@Composable
internal fun StationLogo(station: Track?, size: Dp, modifier: Modifier = Modifier) =
    Cover(station?.shownCover(), size, modifier, shape = RoundedCornerShape(size * 0.26f), whole = true, name = station?.title)

/** The song on air with the logo of its station in the corner, or that logo alone. */
@Composable
internal fun StationArt(state: PlayerUiState, size: Dp, playing: Boolean, square: Boolean = false) {
    val station = state.loadedTrack ?: state.current?.track
    val song = state.onAir?.cover
    if (song == null) return if (size < 120.dp) StationLogo(station, size) else MorphingCover(station?.shownCover(), size, playing, logo = true, name = station?.title)
    Box(Modifier.size(size)) {
        if (square) Cover(song, size, shape = RoundedCornerShape(size * 0.27f)) else MorphingCover(song, size, playing)
        val logo = if (size < 72.dp) 26.dp else if (size < 120.dp) 34.dp else size * 0.26f
        val edge = if (size < 120.dp) 3.dp else 6.dp
        Box(
            Modifier.align(Alignment.BottomEnd).offset(edge, edge).clip(RoundedCornerShape(logo * 0.26f + edge))
                .background(MaterialTheme.colorScheme.surfaceContainer).padding(edge),
        ) { StationLogo(station, logo) }
    }
}

/** In place of the position: "Live", then a wave over the whole width, flat on pause. */
@Composable
internal fun LiveLine(player: PlayerController, playing: Boolean, modifier: Modifier = Modifier, height: Dp = 28.dp) = BoxWithConstraints(modifier) {
    val state by player.state.collectAsState()
    LiveRow(player, state.adBreak, playing, height, wide = maxWidth >= 420.dp)
}

/** What to say of a station that is lowered. */
private fun lowered(why: AdBreak) = tr(if (why == AdBreak.NoSong) "No music, sound lowered" else "Adverts, sound lowered")

/** [why]: the station is lowered. */
@Composable
private fun LiveRow(player: PlayerController, why: AdBreak?, playing: Boolean, height: Dp, wide: Boolean) {
    val lowered = why != null
    val colors = MaterialTheme.colorScheme
    val ink = if (playing) colors.onTertiaryContainer else colors.onSurfaceVariant
    val wave = rememberWave(playing)
    Row(Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.height(height).clip(CircleShape).background(if (playing) colors.tertiaryContainer else colors.surfaceContainerHighest).padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(ink))
            Text(if (!playing) tr("Paused") else why?.let(::lowered) ?: tr("Live"), fontSize = TextSize.Small, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
        }
        val line = if (playing) colors.primary else colors.secondaryContainer
        Canvas(Modifier.weight(1f).height(height)) { drawLiveWave(wave, line) }
        if (lowered || (playing && player.offersAdButton)) {
            val label = tr(if (lowered) "Bring the sound back" else "These are adverts")
            MorphButton(player::toggleAdBreak, label, height = height, container = if (lowered) colors.primary else colors.surfaceContainerHighest, content = if (lowered) colors.onPrimary else colors.onSurfaceVariant, tooltip = !wide) {
                Icon(if (lowered) LineIcons.Volume else LineIcons.Mute, null, Modifier.padding(start = 12.dp, end = if (wide) 0.dp else 12.dp).size(16.dp))
                if (wide) Text(label, Modifier.padding(end = 12.dp), fontSize = TextSize.Small, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** Name of the song, or of the station when it says nothing: on two lines rather than cut. */
@Composable
internal fun StationNames(state: PlayerUiState, modifier: Modifier, large: Boolean) = Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    val song = state.onAir
    val search = LocalSongSearch.current
    Column(Modifier.weight(1f)) {
        Text(
            state.shown?.title.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = if (large) MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp, lineHeight = 40.sp) else MaterialTheme.typography.titleLarge,
        )
        // On the narrow layout, the name of the station has no other place.
        val line = if (large) song?.artist else state.byline
        if (!line.isNullOrBlank()) Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (song != null && search != null) {
        MorphIconButton(LineIcons.Search, tr("Search in {}", search.source), if (large) 56.dp else 48.dp, square = true) { search.run(song.query) }
    }
}

/** The live line and what is under it, then the buttons: favourite, stations, sleep timer. */
@Composable
internal fun StationControls(player: PlayerController, small: Boolean) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    Column(Modifier.fillMaxWidth()) {
        LiveLine(player, playing = !engine.isPaused)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val station = (state.loadedTrack ?: state.current?.track)?.title
            Text(
                if (state.onAir != null) station.orEmpty() else tr("No song announced"), Modifier.weight(1f),
                fontSize = TextSize.Small, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            StreamQuality(player, state)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = if (small) 4.dp else 14.dp), contentAlignment = Alignment.Center) {
            val side = if (small) 44.dp else if (maxWidth < 340.dp) 48.dp else 56.dp
            val timer = if (state.sleepTimerEndsAt != null) TIMER_ROOM else 0.dp
            // What the heart and the timer leave, without the gaps.
            val room = maxWidth - side * 2 - timer - 32.dp
            val height = if (small) 48.dp else (room / 4.4f).coerceIn(48.dp, 76.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StationHeart(player, state, side, filled = true)
                TransportGroup(
                    engine.isPaused, state.isLoading || engine.isBuffering, state.canNext, player::previous, player::togglePlay, player::next,
                    height = height, playWidth = (room - height * 2).coerceIn(48.dp, height * 2.4f), tag = "now playing",
                )
                SleepButton(player, side, filled = true)
            }
        }
    }
}

private val TIMER_ROOM = 28.dp

/** Technical quality of the stream; a click offers the other ones when the station has several. */
@Composable
internal fun StreamQuality(player: PlayerController, state: PlayerUiState) {
    val label = state.streamLabel ?: return
    val servers = state.loadedTrack?.servers.orEmpty()
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            label, Modifier.clip(Corners.Item).clickable(enabled = servers.size > 1) { open = true }, fontSize = TextSize.Small,
            color = if (servers.size > 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            servers.forEachIndexed { i, server ->
                DropdownMenuItem({ MenuText(server.title ?: "Quality ${server.quality}", if (i == state.serverIndex) FontWeight.Bold else FontWeight.Normal) }, onClick = { open = false; player.changeServer(i) })
            }
        }
    }
}

/** Keeps the station, never the song on air. Nothing when the source has no favourites, but its place stays: the buttons do not move. */
@Composable
internal fun StationHeart(player: PlayerController, state: PlayerUiState, size: Dp, filled: Boolean) {
    val liked = state.liked ?: return Spacer(Modifier.size(size))
    val label = tr(if (liked) "Remove from favourites" else "Add to favourites")
    val icon = if (liked) LineIcons.HeartFilled else LineIcons.Heart
    if (!filled) return BarButton(icon, label, size = size, iconSize = 22.dp) { player.toggleLike() }
    val colors = MaterialTheme.colorScheme
    MorphIconButton(icon, label, size, square = true, container = colors.surfaceContainerHighest, content = colors.onSurface) { player.toggleLike() }
}

/** Sleep timer: the minutes left are written on the button. A station never ends, so "end of track" is not offered. */
@Composable
internal fun SleepButton(player: PlayerController, size: Dp, filled: Boolean) {
    val state by player.state.collectAsState()
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val endsAt = state.sleepTimerEndsAt
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAt, open) {
        while (endsAt != null) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(if (open) 1_000 else 10_000) }
    }
    val left = endsAt?.let { (it - now).coerceAtLeast(0) }
    Box {
        if (left != null) {
            MorphButton({ open = true }, tr("Sleep timer"), Modifier.width(size + TIMER_ROOM), size, container = colors.tertiaryContainer, content = colors.onTertiaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Signs.MoonFilled, tr("Sleep timer"), Modifier.size(20.dp))
                    Text("${minutesLeft(left)}", fontSize = TextSize.Body, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        } else if (filled) {
            MorphIconButton(Signs.Moon, tr("Sleep timer"), size, square = true, container = colors.surfaceContainerHighest, content = colors.onSurface) { open = true }
        } else {
            BarButton(Signs.Moon, tr("Sleep timer"), size = size, iconSize = 22.dp) { open = true }
        }
        DropdownMenu(open, onDismissRequest = { open = false }, shape = Corners.Pane, containerColor = colors.surfaceContainerHigh) {
            SleepChoices(left) { delay -> player.setSleepTimer(delay); open = false }
        }
    }
}

/** Minutes to write on the button: rounded up, so that it never says 0 while the timer runs. */
internal fun minutesLeft(ms: Long): Long = (ms + 59_999) / 60_000

@Composable
internal fun SleepChoices(left: Long?, onChoice: (Long?) -> Unit) = Column(Modifier.width(320.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Sleep timer"), style = MaterialTheme.typography.titleMedium)
            if (left != null) Text(tr("Stops in {}", formatDuration(left)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (left != null) MorphButton({ onChoice(null) }, tr("Off"), Modifier.width(88.dp), 40.dp, tooltip = false) { Text(tr("Off"), maxLines = 1) }
    }
    val colors = MaterialTheme.colorScheme
    listOf(15, 30, 45, 60, 90, 120).chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { m ->
                MorphButton({ onChoice(m * 60_000L) }, "$m min", Modifier.weight(1f), 44.dp, square = true, container = colors.surfaceContainerHighest, content = colors.onSurface, tooltip = false) {
                    Text("$m min", maxLines = 1)
                }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        var time by remember { mutableStateOf("") }
        val wait = SleepClock.delayUntil(time)
        EchoField(time, { time = it.take(5) }, Modifier.width(110.dp), singleLine = true, placeholder = { Text("23:30") })
        // Counted again at the click: the menu may have stayed open for a while.
        ChoiceChip(selected = false, enabled = wait != null, onClick = { SleepClock.delayUntil(time)?.let(onChoice) }, label = { Text(tr("At this time"), maxLines = 1) })
    }
}

/** Songs that the current station has announced, newest first. */
@Composable
private fun rememberHeardHere(player: PlayerController, station: QueueItem?): List<HeardSong> {
    val heard by player.heard.items.collectAsState()
    return remember(heard, station?.uid) { if (station == null) emptyList() else heard.filter { it.station.isSameAs(station) }.take(HEARD_HERE) }
}

private const val HEARD_HERE = 50

/** The tabs, or nothing when only the stations are left to show: no song was announced, and there are no subtitles here. */
@Composable
internal fun StationTabs(player: PlayerController, modifier: Modifier = Modifier) {
    val state by player.state.collectAsState()
    val songs = rememberHeardHere(player, state.current).isNotEmpty()
    val tabs = StationTab.entries.filter { it == StationTab.Stations || it == StationTab.Heard && songs || it == StationTab.Subtitles && LocalStationCaptions.current != null }
    if (tabs.size < 2) return
    val shown = if (stationTab in tabs) stationTab else StationTab.Stations
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
        tabs.forEach { t -> ChoiceChip(t == shown, { stationTab = t }, { Text(tr(t.label), Modifier.padding(horizontal = 6.dp), maxLines = 1) }) }
    }
}

/** What the station played, or the other stations. */
@Composable
internal fun StationPanel(player: PlayerController) {
    val state by player.state.collectAsState()
    val heard = rememberHeardHere(player, state.current)
    val captions = LocalStationCaptions.current
    when {
        stationTab == StationTab.Subtitles && captions != null -> StationSubtitles(player, captions)
        stationTab == StationTab.Heard && heard.isNotEmpty() -> HeardList(heard, state)
        // Songs wait in the queue too: it keeps its order and its handles.
        state.items.withIndex().any { (i, it) -> i != state.index && !it.isStationLike() } -> QueueList(player)
        else -> StationGrid(player, state)
    }
}

private fun QueueItem.isStationLike() = track.artists.isEmpty() && (track.duration ?: 0) <= 0

@Composable
private fun PanelTitle(text: String, count: Int?) = Row(Modifier.padding(start = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(text, style = MaterialTheme.typography.titleLarge)
    if (count != null) Text("$count", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun HeardList(heard: List<HeardSong>, state: PlayerUiState) = Column(Modifier.fillMaxSize()) {
    PanelTitle(tr("Songs heard"), null)
    LazyColumn(Modifier.clip(Corners.Card), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        itemsIndexed(heard, key = { _, it -> it.heardAt }) { i, entry ->
            HeardLine(entry, onAir = i == 0 && state.onAir?.text == entry.song.text, first = i == 0, last = i == heard.lastIndex)
        }
    }
}

@Composable
private fun HeardLine(entry: HeardSong, onAir: Boolean, first: Boolean, last: Boolean) {
    val colors = MaterialTheme.colorScheme
    val search = LocalSongSearch.current
    val song = entry.song
    val ink = if (onAir) colors.onPrimaryContainer else colors.onSurface
    val muted = if (onAir) colors.onPrimaryContainer else colors.onSurfaceVariant
    val shape = if (onAir) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = if (first) 20.dp else 6.dp, topEnd = if (first) 20.dp else 6.dp, bottomStart = if (last) 20.dp else 6.dp, bottomEnd = if (last) 20.dp else 6.dp)
    val actions = heardActions(entry, search, onStation = null)
    ContextMenuArea(items = { actions.menuItems() }) {
        Row(
            Modifier.fillMaxWidth().height(72.dp).clip(shape).background(if (onAir) colors.primaryContainer else colors.surfaceContainer).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (song.cover != null) Cover(song.cover, 48.dp, shape = RoundedCornerShape(14.dp)) else StationLogo(entry.station.track, 48.dp)
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                song.artist?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Text(if (onAir) tr("On air now") else heardTime(entry), fontSize = TextSize.Detail, fontWeight = if (onAir) FontWeight.Bold else FontWeight.Medium, color = muted, maxLines = 1)
            if (search != null) MorphIconButton(LineIcons.Search, tr("Search in {}", search.source), 40.dp, 20.dp, container = androidx.compose.ui.graphics.Color.Transparent, content = ink) { search.run(song.query) }
        }
    }
}

/** The stations of the queue side by side, their whole names under their logos; the last tile leads to the others. */
@Composable
private fun StationGrid(player: PlayerController, state: PlayerUiState) = Column(Modifier.fillMaxSize()) {
    PanelTitle(tr("Stations"), state.items.size)
    val around = LocalStationActions.current
    val source = state.current?.extensionId
    val own = around?.let { rememberOwnFavourites(source, it.actions) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = columnsFor(maxWidth)
        // In the side panel the logo leaves room for the signs in the corners.
        val logo = if ((maxWidth - TILE_GAP * (columns - 1)) / columns < 176.dp) 84.dp else 108.dp
        val grid = rememberLazyGridState(state.index.coerceAtLeast(0))
        LaunchedEffect(state.index) { if (state.index >= 0 && grid.layoutInfo.visibleItemsInfo.none { it.index == state.index }) runCatching { grid.animateScrollToItem(state.index) } }
        LazyVerticalGrid(
            GridCells.Fixed(columns), Modifier.fillMaxSize().clip(Corners.Card), grid,
            verticalArrangement = Arrangement.spacedBy(TILE_GAP), horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
        ) {
            itemsIndexed(state.items, key = { _, it -> it.uid }) { i, item ->
                StationTile(
                    item.track, logo, current = i == state.index, favourite = own?.takeIf { item.extensionId == source }?.holds(item.track),
                    onFavourite = { around?.actions?.setFavourite(item.extensionId, item.track, it) },
                    onRemove = { player.remove(i) }, onClick = { if (i != state.index) player.jumpTo(i) },
                )
            }
            if (around != null && source != null) {
                val span = lastSpan(state.items.size, columns)
                item("find", span = { GridItemSpan(span) }) { FindTile(tall = span < columns, wide = span > 1) { around.find(source) } }
            }
        }
    }
}

private val TILE_GAP = 8.dp
private val TILE_HEIGHT = 196.dp

internal fun columnsFor(width: Dp): Int {
    val tile = if (width < 400.dp) 136.dp else 168.dp
    return ((width + TILE_GAP) / (tile + TILE_GAP)).toInt().coerceAtLeast(1)
}

/** Columns that the last tile covers, so that no row is left with a hole. */
internal fun lastSpan(stations: Int, columns: Int): Int = columns - stations % columns

@Composable
private fun StationTile(station: Track, logo: Dp, current: Boolean, favourite: Boolean?, onFavourite: (Boolean) -> Unit, onRemove: () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = if (current) colors.onPrimaryContainer else colors.onSurface
    val remove = ItemAction(tr("Remove")) { onRemove() }
    ContextMenuArea(items = { listOf(remove).menuItems() }) {
        Box(Modifier.fillMaxWidth().height(TILE_HEIGHT).clip(RoundedCornerShape(if (current) 44.dp else 24.dp)).background(if (current) colors.primaryContainer else colors.surfaceContainer)) {
            Column(
                Modifier.fillMaxSize().clickable(onClickLabel = tr("Play the station"), role = Role.Button, onClick = onClick).padding(start = 12.dp, end = 12.dp, top = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StationLogo(station, logo)
                Text(station.title, fontSize = TextSize.Body, lineHeight = 19.sp, fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val edge = if (current) 10.dp else 4.dp
            if (current) Icon(Signs.Playing, tr("Live"), Modifier.align(Alignment.TopStart).padding(start = edge + 6.dp, top = edge + 9.dp).size(20.dp), tint = ink)
            if (favourite != null) Box(Modifier.align(Alignment.TopEnd).padding(top = edge, end = edge)) {
                MorphIconButton(
                    if (favourite) LineIcons.HeartFilled else LineIcons.Heart, tr(if (favourite) "Remove from favourites" else "Add to favourites"), 36.dp, 20.dp,
                    container = androidx.compose.ui.graphics.Color.Transparent, content = if (favourite) ink else ink.copy(alpha = 0.7f),
                ) { onFavourite(!favourite) }
            }
        }
    }
}

@Composable
private fun FindTile(tall: Boolean, wide: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val sign = @Composable { size: Dp ->
        Box(Modifier.size(size).clip(Shapes3.Cookie7).background(colors.primary), contentAlignment = Alignment.Center) {
            Icon(LineIcons.Search, null, Modifier.size(size * 0.4f), tint = colors.onPrimary)
        }
    }
    val base = Modifier.fillMaxWidth().height(if (tall) TILE_HEIGHT else 96.dp).clip(Corners.Card).background(colors.secondaryContainer).clickable(role = Role.Button, onClick = onClick)
    val text = @Composable { modifier: Modifier, align: TextAlign ->
        Text(tr("Find another station"), modifier, style = MaterialTheme.typography.titleMedium, color = colors.onSecondaryContainer, textAlign = align, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    if (wide) Row(base.padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        sign(if (tall) 84.dp else 60.dp)
        text(Modifier.weight(1f), TextAlign.Start)
    } else Column(base.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        sign(84.dp)
        text(Modifier, TextAlign.Center)
    }
}

/** Height of the mini player in this look, see MiniPlayerSize. */
private val MINI_HEIGHT = 128.dp

/** Mini player: no position to show, so the cover and the names take the whole height. */
@Composable
internal fun StationMiniStrip(
    player: PlayerController, state: PlayerUiState, notice: String?, onShowMainWindow: () -> Unit, onOpenNowPlaying: () -> Unit, onClose: () -> Unit,
    volumeButton: @Composable () -> Unit,
) {
    val engine by player.engineState.collectAsState()
    val colors = MaterialTheme.colorScheme
    val playing = !engine.isPaused
    val song = state.onAir
    Row(
        Modifier.fillMaxWidth().height(MINI_HEIGHT).padding(start = 12.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.onDoubleClick(action = onOpenNowPlaying)) { StationArt(state, 104.dp, playing) }
        Column(Modifier.weight(1f)) {
            Row(Modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (playing) colors.tertiaryContainer else colors.outline))
                val station = (state.loadedTrack ?: state.current?.track)?.title
                Text(
                    notice ?: if (!playing) tr("Paused") else state.adBreak?.let(::lowered) ?: if (song != null) station.orEmpty() else tr("Live"), Modifier.weight(1f).padding(horizontal = 6.dp),
                    fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, color = if (notice != null) colors.error else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                BarButton(LineIcons.OpenWindow, tr("Open the main window"), size = 24.dp, iconSize = 15.dp, onClick = onShowMainWindow)
                BarButton(LineIcons.Close, tr("Close"), size = 24.dp, iconSize = 15.dp, onClick = onClose)
            }
            Column(Modifier.fillMaxWidth().height(42.dp).onDoubleClick(action = onOpenNowPlaying), verticalArrangement = Arrangement.Center) {
                val alone = song?.artist == null
                Text(
                    state.shown?.title.orEmpty(), style = MaterialTheme.typography.titleSmall, fontSize = 15.sp, lineHeight = 19.sp, color = colors.onSurface,
                    maxLines = if (alone) 2 else 1, overflow = TextOverflow.Ellipsis,
                )
                if (!alone) Text(song.artist.orEmpty(), fontSize = TextSize.Small, lineHeight = 16.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TransportGroup(
                    engine.isPaused, state.isLoading || engine.isBuffering, state.canNext, player::previous, player::togglePlay, player::next,
                    height = 36.dp, playWidth = 60.dp, gap = 4.dp, tag = "mini player", tooltip = false,
                )
                Spacer(Modifier.weight(1f))
                if (state.liked != null) {
                    BarButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr(if (state.liked == true) "Remove from favourites" else "Add to favourites"), size = 28.dp, iconSize = 18.dp) { player.toggleLike() }
                }
                if (state.adBreak != null || (playing && player.offersAdButton)) {
                    BarButton(LineIcons.Mute, tr(if (state.adBreak != null) "Bring the sound back" else "These are adverts"), size = 28.dp, iconSize = 18.dp, active = state.adBreak != null) { player.toggleAdBreak() }
                }
                volumeButton()
            }
        }
    }
}
