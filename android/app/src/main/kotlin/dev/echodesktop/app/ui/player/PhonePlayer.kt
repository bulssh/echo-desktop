package dev.echodesktop.app.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.platform.VideoSurface
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.BlurredBackdrop
import dev.echodesktop.app.ui.components.BottomSheet
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.IconMenuItem
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.SheetEntry
import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.m3.MorphIconButton
import dev.echodesktop.app.ui.m3.PlayPauseIcon
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.PlayerUiState
import dev.echodesktop.core.playback.QueueItem
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PhoneTab(val label: String) { Lyrics("Lyrics"), Queue("Queue"), Effects("Effects"), Info("Info") }

/** Under this height (16:9 phones), what is used less goes to the menu so that the buttons keep their size. */
private val LOW = 760.dp

/**
 * Player that fills a phone: the cover first. The lyrics, the queue and the effects take its place, and the cover then
 * stands small beside the names. Sideways on the cover changes the track, down closes the player. Held sideways, the
 * phone shows both at once.
 */
@Composable
internal fun PhonePlayer(
    player: PlayerController, lyrics: @Composable (MutableState<Boolean>) -> Unit, effects: @Composable () -> Unit, /** Null while the colours stay grey. */ backdrop: ImageHolder?,
    showVideo: Boolean, shapedCover: Boolean, onClose: () -> Unit, onOpenArtist: () -> Unit, entries: (QueueItem) -> List<IconMenuItem>,
) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val item = state.current
    if (item == null) return LaunchedEffect(Unit) { onClose() }
    val colors = MaterialTheme.colorScheme
    val track = state.shown ?: item.track
    val station = state.isStation
    var tab by remember { mutableStateOf<PhoneTab?>(null) }
    val picker = remember(track.id) { mutableStateOf(false) }
    val playing = !engine.isPaused
    val small = @Composable { size: Dp -> if (station) StationArt(state, size, false) else Cover(track.shownCover(), size, shape = RoundedCornerShape(size * 0.27f)) }
    val large = @Composable { size: Dp ->
        Swipeable(track.id, size, player::next, player::previous, onClose) {
            when {
                showVideo && state.hasVideo -> VideoSurface(player, Modifier.size(size))
                station -> StationArt(state, size, playing && shapedCover)
                else -> MorphingCover(track.shownCover(), size, playing && shapedCover)
            }
        }
    }
    val names = @Composable { big: Boolean, place: Modifier ->
        if (station) StationNames(state, place, large = false) else Column(place) {
            Text(track.title, style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, color = colors.onSurface, maxLines = if (big) 2 else 1, overflow = TextOverflow.Ellipsis)
            state.byline?.takeIf { it.isNotBlank() }?.let {
                Text(it, Modifier.clickable(onClick = onOpenArtist), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val like = @Composable {
        if (!station && state.liked != null) MorphIconButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"), 56.dp, square = true) { player.toggleLike() }
    }
    val panel = @Composable { shown: PhoneTab, place: Modifier ->
        Box(place.clip(RoundedCornerShape(28.dp)).background(colors.surfaceContainer.copy(alpha = 0.72f)).padding(horizontal = 8.dp, vertical = 12.dp)) {
            when {
                station -> StationPanel(player)
                shown == PhoneTab.Lyrics -> lyrics(picker)
                shown == PhoneTab.Queue -> QueueList(player, entries)
                shown == PhoneTab.Effects -> effects()
                else -> TrackDetails(player)
            }
        }
    }
    CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
        // Nothing under the player may be touched through it.
        BoxWithConstraints(Modifier.fillMaxSize().background(colors.surface).clickable(null, null) {}) {
            if (backdrop != null) {
                BlurredBackdrop(backdrop, Modifier.fillMaxSize(), alpha = 0.55f, saturation = 1.2f)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(colors.surface.copy(alpha = 0.35f), colors.surface.copy(alpha = 0.72f), colors.surface.copy(alpha = 0.9f)))))
            }
            val sideways = maxWidth > maxHeight
            val low = maxHeight < LOW
            val inside = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
            if (sideways) Row(inside.padding(horizontal = 8.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Header(state, player, false, picker, onClose, entries) { tab = it }
                    Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        BoxWithConstraints { large(minOf(maxHeight, maxWidth * 0.42f).coerceIn(48.dp, 280.dp)) }
                        names(false, Modifier.weight(1f))
                        like()
                    }
                    Box(Modifier.padding(horizontal = 12.dp)) { ExpressiveControls(player, small = true) }
                    Spacer(Modifier.height(8.dp))
                }
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp, top = 6.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val shown = tab ?: if (state.noLyrics) PhoneTab.Queue else PhoneTab.Lyrics
                    Tabs(player, state, shown, listOf(PhoneTab.Lyrics, PhoneTab.Queue, PhoneTab.Effects)) { tab = it }
                    panel(shown, Modifier.weight(1f).fillMaxWidth())
                }
            } else Column(inside) {
                Header(state, player, low, picker.takeIf { tab == PhoneTab.Lyrics && !station }, onClose, entries) { tab = it }
                val shown = tab
                if (shown == null) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { large(minOf(maxWidth - 48.dp, maxHeight - 12.dp).coerceIn(48.dp, 520.dp)) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = if (low) 6.dp else 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        names(!low, Modifier.weight(1f))
                        like()
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.clickable(null, null) { tab = null }) { small(60.dp) }
                        names(false, Modifier.weight(1f))
                        like()
                    }
                    panel(shown, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp))
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { ExpressiveControls(player, small = shown != null || low, modes = false) }
                if (!low && !station) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BarButton(LineIcons.Shuffle, tr("Shuffle"), active = state.shuffle, size = 48.dp, iconSize = 24.dp) { player.setShuffle(!state.shuffle) }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { StreamQuality(player, state) }
                    RepeatButton(state, player)
                }
                Tabs(player, state, shown, listOf(PhoneTab.Lyrics, PhoneTab.Queue, PhoneTab.Effects), Modifier.padding(horizontal = 16.dp, vertical = if (low) 8.dp else 12.dp)) { tab = if (it == tab) null else it }
            }
        }
    }
}

/** Where the music comes from, between the way out and the menu. */
@Composable
private fun Header(
    state: PlayerUiState, player: PlayerController, /** Shuffle and repeat are only in the menu. */ modes: Boolean, picker: MutableState<Boolean>?, onClose: () -> Unit,
    entries: (QueueItem) -> List<IconMenuItem>, onTab: (PhoneTab) -> Unit,
) = Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val colors = MaterialTheme.colorScheme
    RoundButton(LineIcons.Down, tr("Close"), size = 48.dp, iconSize = 28.dp, onClick = onClose)
    val from = if (state.trackMix) "TrackMix" else state.current?.context?.title
    Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!from.isNullOrBlank()) {
            Text(tr("Playing from"), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
            Text(from, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (picker != null) RoundButton(LineIcons.Search, tr("Choose other lyrics"), size = 48.dp, iconSize = 24.dp) { picker.value = true }
    More(state, player, modes, entries, onTab)
}

@Composable
private fun Tabs(player: PlayerController, state: PlayerUiState, shown: PhoneTab?, offered: List<PhoneTab>, modifier: Modifier = Modifier, onTab: (PhoneTab) -> Unit) =
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.isStation) {
            var sleep by remember { mutableStateOf(false) }
            StationTab.entries.forEach { t ->
                val on = shown != null && stationTab == t
                PlayerTab(tr(t.label), on, Modifier.weight(1f)) { if (on || shown == null) onTab(PhoneTab.Queue); stationTab = t }
            }
            PlayerTab(tr("Sleep timer"), state.sleepTimerEndsAt != null, Modifier.weight(1f)) { sleep = true }
            if (sleep) SleepSheet(player, state) { sleep = false }
        } else offered.forEach { t -> PlayerTab(tr(t.label), t == shown, Modifier.weight(1f)) { onTab(t) } }
    }

@Composable
private fun PlayerTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) =
    ChoiceChip(selected, onClick, { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, modifier.heightIn(min = 48.dp))

/** What has no button of its own on a phone. */
@Composable
private fun More(state: PlayerUiState, player: PlayerController, modes: Boolean, entries: (QueueItem) -> List<IconMenuItem>, onTab: (PhoneTab) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var sleep by remember { mutableStateOf(false) }
    val item = state.current ?: return
    RoundButton(LineIcons.More, tr("More"), size = 48.dp, iconSize = 24.dp) { open = true }
    if (open) BottomSheet({ open = false }) {
        @Composable
        fun entry(icon: ImageVector, label: String, onClick: () -> Unit) = SheetEntry(IconMenuItem(label, icon) { open = false; onClick() })
        if (!state.isStation) {
            entry(LineIcons.TrackMix, tr(if (state.trackMix || state.trackMixLoading) "Stop TrackMix" else "TrackMix: endless mix from this track")) { player.toggleTrackMix() }
            if (modes) {
                entry(LineIcons.Shuffle, tr("Shuffle") + if (state.shuffle) " ✓" else "") { player.setShuffle(!state.shuffle) }
                entry(LineIcons.Repeat, repeatLabel(state.repeat)) { player.setRepeat(state.repeat.toggled()) }
            }
            entries(item).forEach { action -> SheetEntry(action) { open = false; action.onClick() } }
        }
        entry(Signs.Info, tr("Track details") + state.streamLabel?.let { " · $it" }.orEmpty()) { onTab(PhoneTab.Info) }
        if (!state.isStation) entry(Signs.Moon, tr("Sleep timer")) { sleep = true }
    }
    if (sleep) SleepSheet(player, state) { sleep = false }
}

@Composable
private fun SleepSheet(player: PlayerController, state: PlayerUiState, onClose: () -> Unit) = BottomSheet(onClose) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SleepChoices(state.sleepTimerEndsAt?.let { (it - System.currentTimeMillis()).coerceAtLeast(0) }) { player.setSleepTimer(it); onClose() }
        if (!state.isStation) ChoiceChip(state.sleepAtEndOfTrack, { player.sleepAtEndOfTrack(); onClose() }, { Text(tr("End of track")) }, Modifier.width(288.dp).heightIn(min = 48.dp))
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

/**
 * The song being played, above the destinations: a touch opens the player. Sideways on the song brings the next one
 * or the one before; the buttons do not move.
 */
@Composable
internal fun MiniBar(player: PlayerController, onOpen: () -> Unit) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.shown ?: return
    val colors = MaterialTheme.colorScheme
    val duration = engine.durationMs ?: (state.loadedTrack ?: state.current?.track)?.duration ?: 0L
    val done = if (state.isStation || duration <= 0) 0f else (state.positionMs(engine).toFloat() / duration).coerceIn(0f, 1f)
    val line = colors.primary
    val label = tr("Full screen")
    Row(
        Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(26.dp)).background(colors.surfaceContainerHighest.copy(alpha = 0.55f))
            .drawBehind {
                // Between the round corners.
                val y = size.height - 2.5.dp.toPx()
                val start = 22.dp.toPx()
                if (done > 0f) drawLine(line, Offset(start, y), Offset(start + (size.width - 2 * start) * done, y), 2.5.dp.toPx(), StrokeCap.Round)
            }.semantics { contentDescription = label }.clickable(onClickLabel = label, onClick = onOpen).padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val before = state.items.getOrNull(state.index - 1)
        val after = if (state.canNext) state.items.getOrNull(state.index + 1) ?: state.items.firstOrNull() else null
        val scope = rememberCoroutineScope()
        // Another song starts from the middle: it was already there under the finger.
        val x = remember(state.current?.uid) { Animatable(0f) }
        val toNext by rememberUpdatedState { player.next() }
        val toPrevious by rememberUpdatedState { player.jumpTo(player.state.value.index - 1) }
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxHeight().clipToBounds().pointerInput(state.current?.uid, before != null, after != null) {
                val speed = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { speed.resetTracking() },
                    onDragCancel = { scope.launch { x.animateTo(0f, Springs.default()) } },
                    onDragEnd = {
                        val fast = speed.calculateVelocity().x
                        val width = size.width.toFloat()
                        val side = when {
                            after != null && (x.value < -width / 3 || (x.value < 0 && fast < -FLING)) -> -1
                            before != null && (x.value > width / 3 || (x.value > 0 && fast > FLING)) -> 1
                            else -> 0
                        }
                        scope.launch {
                            x.animateTo(side * width, Springs.default())
                            if (side < 0) toNext() else if (side > 0) toPrevious()
                            // The same song again (repeated, or refused): it comes back.
                            if (side != 0) { delay(800); x.snapTo(0f) }
                        }
                    },
                ) { change, amount ->
                    speed.addPosition(change.uptimeMillis, change.position)
                    // Nothing on that side: it resists.
                    val free = if (x.value + amount < 0) after != null else before != null
                    scope.launch { x.snapTo(x.value + if (free) amount else amount / 5) }
                }
            },
        ) {
            val width = constraints.maxWidth
            if (before != null) MiniSong(before.track.shownCover(), before.track.title, before.track.artists.joinToString(", ") { it.name }, false, Modifier.offset { IntOffset(x.value.roundToInt() - width, 0) }.alpha(if (x.value > 0f) 1f else 0f).clearAndSetSemantics { })
            if (after != null) MiniSong(after.track.shownCover(), after.track.title, after.track.artists.joinToString(", ") { it.name }, false, Modifier.offset { IntOffset(x.value.roundToInt() + width, 0) }.alpha(if (x.value < 0f) 1f else 0f).clearAndSetSemantics { })
            val middle = Modifier.offset { IntOffset(x.value.roundToInt(), 0) }
            if (state.isStation) Row(middle.fillMaxSize().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StationArt(state, 48.dp, false)
                MiniNames(track.title, state.error ?: state.byline.orEmpty(), state.error != null)
            } else MiniSong(track.shownCover(), track.title, state.error ?: state.byline.orEmpty(), state.error != null, middle)
        }
        MorphIconButtonPlay(player, engine.isPaused, state.isLoading || engine.isBuffering)
        RoundButton(LineIcons.Forward, tr("Next"), size = 48.dp, iconSize = 24.dp, enabled = state.canNext) { player.next() }
    }
}

/** Speed from which a short movement is enough, in pixels per second. */
private const val FLING = 900f

@Composable
private fun MiniSong(cover: ImageHolder?, title: String, names: String, failed: Boolean, modifier: Modifier) =
    Row(modifier.fillMaxSize().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Cover(cover, 48.dp, shape = RoundedCornerShape(18.dp))
        MiniNames(title, names, failed)
    }

@Composable
private fun MiniNames(title: String, names: String, failed: Boolean) = Column {
    val colors = MaterialTheme.colorScheme
    Text(title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(names, fontSize = TextSize.Small, color = if (failed) colors.error else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun MorphIconButtonPlay(player: PlayerController, paused: Boolean, busy: Boolean) {
    if (busy) return Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { dev.echodesktop.app.ui.components.Spinner(tag = "mini bar", size = 24.dp, strokeWidth = 2.dp) }
    dev.echodesktop.app.ui.m3.MorphButton(
        player::togglePlay, tr(if (paused) "Play" else "Pause"), Modifier.size(48.dp), 48.dp, square = !paused,
        container = MaterialTheme.colorScheme.primaryContainer, content = MaterialTheme.colorScheme.onPrimaryContainer,
    ) { PlayPauseIcon(paused, Modifier.size(24.dp)) }
}
