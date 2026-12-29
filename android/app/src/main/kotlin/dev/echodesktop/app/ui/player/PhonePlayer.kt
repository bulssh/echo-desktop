package dev.echodesktop.app.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.platform.VideoSurface
import dev.echodesktop.app.ui.PageShape
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.MorphIconButton
import dev.echodesktop.app.ui.m3.PlayPauseIcon
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.PlayerUiState
import dev.echodesktop.core.playback.QueueItem
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Player that fills a phone: the cover first. The lyrics, the queue and the details take its place, and the cover then
 * stands small beside the names. Sideways on the cover changes the track, down closes the player.
 */
@Composable
internal fun PhonePlayer(
    player: PlayerController, modifier: Modifier, lyrics: @Composable (MutableState<Boolean>) -> Unit, showVideo: Boolean, shapedCover: Boolean,
    onClose: () -> Unit, onOpenArtist: () -> Unit, onEffects: () -> Unit, onDownload: (QueueItem) -> Unit, downloaded: (String) -> Boolean,
) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val item = state.current
    if (item == null) return LaunchedEffect(Unit) { onClose() }
    val track = state.shown ?: item.track
    val station = state.isStation
    var tab by remember { mutableStateOf<SidePanelTab?>(null) }
    val shown = tab?.shownFor(state.noLyrics)
    val picker = remember(track.id) { mutableStateOf(false) }
    val playing = !engine.isPaused
    val names = @Composable { large: Boolean, place: Modifier ->
        if (station) StationNames(state, place, large = false) else Column(place) {
            Text(track.title, style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis)
            state.byline?.takeIf { it.isNotBlank() }?.let {
                Text(it, Modifier.clickable(onClick = onOpenArtist), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val like = @Composable {
        if (!station && state.liked != null) MorphIconButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"), 52.dp, square = state.liked == true) { player.toggleLike() }
    }
    OverCover {
        Box(modifier) {
            PlayerBackdrop(track.shownCover(), dynamicColors = true)
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(LineIcons.Down, tr("Close"), size = 48.dp, iconSize = 28.dp, onClick = onClose)
                    Text(
                        if (state.trackMix) "TrackMix" else item.context?.title.orEmpty(), Modifier.weight(1f).padding(horizontal = 8.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (shown == SidePanelTab.Lyrics) RoundButton(LineIcons.Search, tr("Choose other lyrics"), size = 48.dp, iconSize = 24.dp) { picker.value = true }
                    if (!station) SleepButton(player, 48.dp, filled = false)
                    More(state, player, onEffects, onDownload, downloaded)
                }
                if (shown == null) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val size = minOf(maxWidth - 48.dp, maxHeight - 16.dp).coerceIn(48.dp, 520.dp)
                        Swipeable(track.id, size, player::next, player::previous, onClose) {
                            when {
                                showVideo && state.hasVideo -> VideoSurface(player, Modifier.size(size))
                                station -> StationArt(state, size, playing && shapedCover)
                                Look.material3 -> MorphingCover(track.shownCover(), size, playing && shapedCover)
                                else -> Cover(track.shownCover(), size, shape = RoundedCornerShape(16.dp))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        names(true, Modifier.weight(1f))
                        like()
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.clickable(null, null) { tab = null }) { if (station) StationArt(state, 60.dp, false) else Cover(track.shownCover(), 60.dp, shape = RoundedCornerShape(16.dp)) }
                        names(false, Modifier.weight(1f))
                        like()
                    }
                    Box(
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
                            .then(if (Look.material3) Modifier.clip(PageShape).background(MaterialTheme.colorScheme.surface) else Modifier).padding(horizontal = 8.dp, vertical = 12.dp),
                    ) {
                        when {
                            station -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { StationTabs(player, Modifier.padding(horizontal = 8.dp)); StationPanel(player) }
                            shown == SidePanelTab.Queue -> QueueList(player)
                            shown == SidePanelTab.Lyrics -> lyrics(picker)
                            else -> TrackDetails(player)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { ExpressiveControls(player, small = shown != null) }
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    if (station) ChoiceChip(shown != null, { tab = if (shown == null) SidePanelTab.Queue else null }, { Text(tr("Stations"), Modifier.padding(horizontal = 10.dp), maxLines = 1) })
                    else SidePanelTab.offered(state.noLyrics).forEach { t ->
                        ChoiceChip(t == shown, { tab = if (t == shown) null else t }, { Text(tr(t.name), Modifier.padding(horizontal = 6.dp), maxLines = 1) })
                    }
                }
            }
        }
    }
}

/** What has no button of its own on a phone. */
@Composable
private fun More(state: PlayerUiState, player: PlayerController, onEffects: () -> Unit, onDownload: (QueueItem) -> Unit, downloaded: (String) -> Boolean) {
    var open by remember { mutableStateOf(false) }
    val item = state.current ?: return
    Box {
        RoundButton(LineIcons.More, tr("More"), size = 48.dp, iconSize = 24.dp) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            @Composable
            fun entry(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) =
                DropdownMenuItem({ MenuText(label) }, leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) }, enabled = enabled, onClick = { open = false; onClick() })
            if (!state.isStation) entry(LineIcons.TrackMix, tr(if (state.trackMix || state.trackMixLoading) "Stop TrackMix" else "TrackMix: endless mix from this track")) { player.toggleTrackMix() }
            entry(Signs.Equalizer, tr("Audio effects"), onClick = onEffects)
            if (!state.isStation && item.extensionId != OfflineExtension.ID) {
                if (downloaded(item.track.id)) entry(LineIcons.Check, tr("Downloaded"), enabled = false) {} else entry(LineIcons.ArrowDown, tr("Download this track")) { onDownload(item) }
            }
        }
    }
}

/** [content] follows the finger: sideways for another track, down to close. */
@Composable
private fun Swipeable(key: Any?, size: Dp, onNext: () -> Unit, onPrevious: () -> Unit, onClose: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val x = remember { Animatable(0f) }
    val y = remember { Animatable(0f) }
    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    val close by rememberUpdatedState(onClose)
    // The next cover comes to the middle, wherever the finger left the last one.
    LaunchedEffect(key) { x.snapTo(0f) }
    Box(
        Modifier.size(size).pointerInput(Unit) {
            var sideways: Boolean? = null
            detectDragGestures(
                onDragStart = { sideways = null },
                onDragEnd = {
                    val far = this.size.width / 4f
                    when {
                        x.value < -far -> next()
                        x.value > far -> previous()
                        y.value > far -> close()
                    }
                    scope.launch { x.animateTo(0f, Springs.default()) }
                    scope.launch { y.animateTo(0f, Springs.default()) }
                },
                onDragCancel = { scope.launch { x.snapTo(0f); y.snapTo(0f) } },
            ) { change, amount ->
                change.consume()
                val side = sideways ?: (abs(amount.x) > abs(amount.y)).also { sideways = it }
                scope.launch { if (side) x.snapTo(x.value + amount.x) else y.snapTo((y.value + amount.y).coerceAtLeast(0f)) }
            }
        }.graphicsLayer {
            translationX = x.value
            translationY = y.value
            alpha = 1f - (abs(x.value) / this.size.width.coerceAtLeast(1f)).coerceAtMost(0.6f)
        },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The song being played, above the destinations: a touch opens the player. */
@Composable
internal fun MiniBar(player: PlayerController, onOpen: () -> Unit) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.shown ?: return
    val colors = MaterialTheme.colorScheme
    val duration = engine.durationMs ?: (state.loadedTrack ?: state.current?.track)?.duration ?: 0L
    val done = if (state.isStation || duration <= 0) 0f else (state.positionMs(engine).toFloat() / duration).coerceIn(0f, 1f)
    val line = colors.primary
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).height(64.dp).clip(RoundedCornerShape(22.dp))
            .background(if (Look.material3) colors.surfaceContainerHigh else colors.surfaceVariant)
            .drawBehind { drawRect(line, topLeft = androidx.compose.ui.geometry.Offset(0f, this.size.height - 3.dp.toPx()), size = Size(this.size.width * done, 3.dp.toPx())) }
            .clickable(onClickLabel = tr("Full screen"), onClick = onOpen).padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.isStation) StationArt(state, 48.dp, false) else Cover(track.shownCover(), 48.dp, shape = RoundedCornerShape(14.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(state.error ?: state.byline.orEmpty(), fontSize = TextSize.Small, color = if (state.error != null) colors.error else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MorphIconButtonPlay(player, engine.isPaused, state.isLoading || engine.isBuffering)
        RoundButton(LineIcons.Forward, tr("Next"), size = 48.dp, iconSize = 24.dp, enabled = state.canNext) { player.next() }
    }
}

@Composable
private fun MorphIconButtonPlay(player: PlayerController, paused: Boolean, busy: Boolean) {
    if (busy) return Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { dev.echodesktop.app.ui.components.Spinner(tag = "mini bar", size = 24.dp, strokeWidth = 2.dp) }
    dev.echodesktop.app.ui.m3.MorphButton(
        player::togglePlay, tr(if (paused) "Play" else "Pause"), Modifier.size(48.dp), 48.dp, square = !paused,
        container = MaterialTheme.colorScheme.primaryContainer, content = MaterialTheme.colorScheme.onPrimaryContainer,
    ) { PlayPauseIcon(paused, Modifier.size(24.dp)) }
}
