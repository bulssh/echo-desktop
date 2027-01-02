package dev.echodesktop.app.ui.player

import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.components.stationName
import dev.echodesktop.app.ui.components.MenuText
import androidx.compose.ui.unit.Dp
import dev.echodesktop.app.ui.hover
import dev.echodesktop.app.ui.pane
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.LeftToRight
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.Tooltip
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.PlayerUiState
import dev.echodesktop.core.playback.RepeatMode
import dev.echodesktop.app.ui.components.sliderKeys
import dev.echodesktop.app.ui.LocalSongSearch
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.drawThickTrack
import dev.echodesktop.app.ui.m3.drawWaveTrack
import dev.echodesktop.app.ui.m3.rememberWave
import kotlin.math.roundToInt

/** Bottom player bar: always visible, keyboard and trackpad friendly. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun PlayerBar(
    player: PlayerController,
    volume: Int,
    onVolume: (Int) -> Unit,
    onToggleQueue: () -> Unit,
    onOpenArtist: () -> Unit,
    onOpenNowPlaying: () -> Unit = {},
    onMiniPlayer: () -> Unit = {},
    /** Downloads the current track; null hides the button (local tracks). */
    onDownload: (() -> Unit)? = null,
    downloaded: Boolean = false,
    /** Tab of the side panel on screen, null when it is closed. */
    panel: SidePanelTab? = null,
    onPanel: (SidePanelTab) -> Unit = {},
    /** The audio effects are on screen. */
    effectsOpen: Boolean = false,
    onEffects: () -> Unit = {},
) {
    if (Look.material3) {
        return ExpressivePlayerBar(player, volume, onVolume, panel, onPanel, effectsOpen, onEffects, onOpenArtist, onOpenNowPlaying, onMiniPlayer, onDownload, downloaded)
    }
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    // The bar stays visible with an empty state, so the layout never jumps when playback starts.
    val track = state.shown
    var seeking by remember { mutableStateOf<Float?>(null) }
    val duration = if (state.isLive) 0L else engine.durationMs ?: track?.duration ?: 0L

    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // Below ~1000 dp the secondary buttons and the volume slider move to the "more" menu.
    val compact = maxWidth < 1000.dp
    // Below ~760 dp: two lines (seek bar, then track and transport), the rest in the "more" menu.
    val narrow = maxWidth < PLAYER_NARROW_WIDTH
    val more: @Composable () -> Unit = {
        MoreMenu(
            state, player, volume, onVolume, transport = narrow, likeAndDownload = compact,
            onMiniPlayer = onMiniPlayer, onOpenNowPlaying = onOpenNowPlaying, onDownload = onDownload, downloaded = downloaded,
        )
    }
    if (narrow) {
        Column(Modifier.fillMaxWidth().background(colors.pane)) {
            PositionRow(state.isLive, seeking, state.positionMs(engine), duration, { seeking = it }, Modifier.padding(horizontal = 8.dp)) {
                seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null
            }
            Row(
                Modifier.fillMaxWidth().height(58.dp).padding(start = 12.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (track == null) {
                    Box(Modifier.size(42.dp).clip(Corners.Item).background(colors.pane), contentAlignment = Alignment.Center) {
                        Icon(LineIcons.Music, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    }
                } else {
                    Cover(track.shownCover(), 42.dp, Modifier.clickable(onClick = onOpenNowPlaying), shape = Corners.Item, whole = track.stationName != null, name = track.stationName)
                }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(track?.title ?: tr("Nothing playing"), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Body,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(enabled = track != null, onClick = onOpenNowPlaying))
                    // Two lines only: an error takes the place of the artists.
                    val error = state.error
                    if (error != null) {
                        Text(dev.echodesktop.app.i18n.I18n.message(error), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Detail, color = colors.error)
                    } else {
                        Text(state.byline ?: tr("Pick a track to start listening"), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, fontSize = TextSize.Detail, color = colors.onSurfaceVariant,
                            modifier = Modifier.clickable(enabled = track != null, onClick = onOpenArtist))
                    }
                }
                LeftToRight {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BarButton(LineIcons.Rewind, tr("Previous"), iconSize = 22.dp) { player.previous() }
                        PlayButton(loading = state.isLoading || engine.isBuffering, paused = engine.isPaused, size = 40.dp, iconSize = 24.dp) { player.togglePlay() }
                        BarButton(LineIcons.Forward, tr("Next"), enabled = state.canNext, iconSize = 22.dp) { player.next() }
                    }
                }
                PanelButton(state.noLyrics, onToggleQueue)
                more()
            }
        }
        return@BoxWithConstraints
    }
    Column(Modifier.fillMaxWidth().background(colors.pane)) {
        Row(
            Modifier.fillMaxWidth().height(88.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Left: cover, title and artists, like.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (track == null) {
                    Box(Modifier.size(54.dp).clip(Corners.Item).background(colors.pane), contentAlignment = Alignment.Center) {
                        Icon(LineIcons.Music, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(tr("Nothing playing"), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                        Text(tr("Pick a track to start listening"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = TextSize.Detail, color = colors.onSurfaceVariant)
                    }
                } else {
                Cover(track.shownCover(), 54.dp, Modifier.clickable(onClick = onOpenNowPlaying), shape = Corners.Item, whole = track.stationName != null, name = track.stationName)
                Column(Modifier.weight(1f, fill = false)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f, fill = false).clickable(onClick = onOpenNowPlaying))
                        state.streamLabel?.let { QualityBadge(it) }
                    }
                    Text(state.byline.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = TextSize.Detail, color = colors.onSurfaceVariant,
                        modifier = Modifier.clickable(onClick = onOpenArtist))
                    state.error?.let {
                        Text(dev.echodesktop.app.i18n.I18n.message(it), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Small, color = colors.error)
                    }
                }
                // Compact bar: like and download move to the "more" menu, so the title keeps its room.
                if (state.liked != null && !compact) {
                    BarButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like")) { player.toggleLike() }
                }
                if (!compact) {
                    if (downloaded) {
                        BarButton(LineIcons.Check, tr("Downloaded")) {}
                    } else if (onDownload != null) {
                        BarButton(LineIcons.ArrowDown, tr("Download this track"), onClick = onDownload)
                    }
                }
                }
            }
            // Centre: transport and position.
            Column(Modifier.weight(1.35f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                LeftToRight {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BarButton(LineIcons.Shuffle, tr("Shuffle"), active = state.shuffle) { player.setShuffle(!state.shuffle) }
                        BarButton(LineIcons.Rewind, tr("Previous"), size = 40.dp, iconSize = 24.dp) { player.previous() }
                        PlayButton(loading = state.isLoading || engine.isBuffering, paused = engine.isPaused) { player.togglePlay() }
                        BarButton(LineIcons.Forward, tr("Next"), enabled = state.canNext, size = 40.dp, iconSize = 24.dp) { player.next() }
                        Box {
                            BarButton(LineIcons.Repeat, repeatLabel(state.repeat), active = state.repeat != RepeatMode.Off) {
                                player.setRepeat(state.repeat.toggled())
                            }
                            if (state.repeat == RepeatMode.One) {
                                Text("1", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = colors.onSurface, modifier = Modifier.align(Alignment.TopEnd).padding(end = 4.dp))
                            }
                        }
                        TrackMixButton(state, player)
                    }
                }
                PositionRow(state.isLive, seeking, state.positionMs(engine), duration, { seeking = it }) {
                    seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null
                }
            }
            // Right: mini player, queue and lyrics panel, volume.
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (!compact) BarButton(LineIcons.MiniPlayer, tr("Mini player")) { onMiniPlayer() }
                PanelButton(state.noLyrics, onToggleQueue)
                if (!compact) BarButton(LineIcons.Expand, tr("Full-screen player (F11)")) { onOpenNowPlaying() }
                if (compact) more()
                BarButton(if (volume == 0) LineIcons.Mute else LineIcons.Volume, tr("Volume")) { onVolume(if (volume == 0) 70 else 0) }
                if (!compact) ThinSlider(
                    value = volume / 100f, onValueChange = { onVolume((it * 100).roundToInt()) },
                    modifier = Modifier.width(96.dp).onPointerEvent(PointerEventType.Scroll) {
                        val dy = it.changes.first().scrollDelta.y
                        onVolume((volume - (dy * 5).toInt()).coerceIn(0, 100))
                    },
                )
            }
        }
    }
    }
}

/** Play / pause button of the player bar (a spinner while loading). */
@Composable
private fun PlayButton(loading: Boolean, paused: Boolean, size: Dp = 48.dp, iconSize: Dp = 28.dp, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Tooltip(tr(if (paused) "Play" else "Pause")) {
        Box(
            Modifier.size(size).clip(CircleShape).background(if (hovered) colors.hover else Color.Transparent)
                .hoverable(interaction).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            when {
                loading -> dev.echodesktop.app.ui.components.Spinner(tag = "player bar", size = 20.dp, strokeWidth = 2.dp, color = colors.onSurface)
                paused -> Icon(LineIcons.Play, tr("Play"), Modifier.size(iconSize), tint = colors.onSurface)
                else -> Icon(LineIcons.Pause, tr("Pause"), Modifier.size(iconSize), tint = colors.onSurface)
            }
        }
    }
}

/** Elapsed time, seek bar and duration (or the "Live" mark). */
@Composable
internal fun PositionRow(
    isLive: Boolean,
    seeking: Float?,
    positionMs: Long,
    duration: Long,
    onSeeking: (Float) -> Unit,
    modifier: Modifier = Modifier,
    playing: Boolean? = null,
    onSeekDone: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    LeftToRight {
        // The other look never applied the modifier here: its margins stay as they are.
        Row((if (Look.material3) modifier else Modifier).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isLive) {
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(colors.error))
                    Text(tr("Live"), fontSize = TextSize.Small, color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.weight(1f))
            } else {
                val position = seeking?.let { (it * duration).toLong() } ?: positionMs
                Text(formatDuration(position), fontSize = TextSize.Small, color = colors.onSurfaceVariant, modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
                ThinSlider(
                    value = seeking ?: if (duration > 0) (positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    onValueChange = onSeeking,
                    onValueChangeFinished = onSeekDone,
                    enabled = duration > 0,
                    // Arrows: 5 s, Shift/Page: 30 s.
                    keyStep = if (duration > 0) 5_000f / duration else 0.05f,
                    keyBigStep = if (duration > 0) 30_000f / duration else 0.25f,
                    keySnap = false,
                    playing = playing,
                    modifier = Modifier.weight(1f),
                )
                Text(formatDuration(duration), fontSize = TextSize.Small, color = colors.onSurfaceVariant, modifier = Modifier.width(40.dp))
            }
        }
    }
}

/** Below this width the player bar uses two lines and keeps only the main buttons. */
internal val PLAYER_NARROW_WIDTH = 760.dp

/**
 * "More" button of a compact player bar: what no longer fits in the bar (mini player, full-screen
 * player, volume slider; with [transport] shuffle, repeat and TrackMix; with [likeAndDownload] like and download).
 */
@Composable
internal fun MoreMenu(
    state: PlayerUiState,
    player: PlayerController,
    volume: Int,
    onVolume: (Int) -> Unit,
    transport: Boolean,
    likeAndDownload: Boolean,
    onMiniPlayer: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onDownload: (() -> Unit)?,
    downloaded: Boolean,
    trackMix: Boolean = transport,
    volumeSlider: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        BarButton(LineIcons.More, tr("More")) { open = true }
        androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
            @Composable
            fun item(icon: ImageVector, label: String, active: Boolean = false, enabled: Boolean = true, close: Boolean = true, onClick: () -> Unit) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { MenuText(label) },
                    leadingIcon = { Icon(icon, null, Modifier.size(18.dp), tint = colors.onSurface) },
                    trailingIcon = if (active) { { Icon(LineIcons.Check, null, Modifier.size(16.dp), tint = colors.onSurface) } } else null,
                    enabled = enabled,
                    onClick = { onClick(); if (close) open = false },
                )
            }
            if (transport) {
                item(LineIcons.Shuffle, tr("Shuffle"), active = state.shuffle, close = false) { player.setShuffle(!state.shuffle) }
                item(LineIcons.Repeat, repeatLabel(state.repeat), active = state.repeat != RepeatMode.Off, close = false) {
                    player.setRepeat(state.repeat.toggled())
                }
            }
            if (trackMix) {
                item(
                    LineIcons.TrackMix, tr(if (state.trackMix || state.trackMixLoading) "Stop TrackMix" else "TrackMix: endless mix from this track"),
                    active = state.trackMix, enabled = state.current != null || state.trackMix || state.trackMixLoading,
                ) { player.toggleTrackMix() }
            }
            if (likeAndDownload) {
                if (state.liked != null) {
                    item(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"), active = state.liked == true, close = false) { player.toggleLike() }
                }
                if (downloaded) item(LineIcons.Check, tr("Downloaded"), active = true, enabled = false) {}
                else if (onDownload != null) item(LineIcons.ArrowDown, tr("Download this track"), onClick = onDownload)
                HorizontalDivider(color = colors.outlineVariant)
            }
            val songSearch = LocalSongSearch.current
            state.onAir?.let { song ->
                if (songSearch != null) item(LineIcons.Search, tr("Search in {}", songSearch.source)) { songSearch.run(song.query) }
            }
            item(LineIcons.MiniPlayer, tr("Mini player"), onClick = onMiniPlayer)
            item(LineIcons.Expand, tr("Full-screen player (F11)"), onClick = onOpenNowPlaying)
            if (volumeSlider) {
            // Volume: mute button and slider (the wheel over the slider also works).
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BarButton(if (volume == 0) LineIcons.Mute else LineIcons.Volume, tr("Volume")) { onVolume(if (volume == 0) 70 else 0) }
                ThinSlider(value = volume / 100f, onValueChange = { onVolume((it * 100).roundToInt()) }, modifier = Modifier.width(150.dp))
                Text("$volume", fontSize = TextSize.Small, color = colors.onSurfaceVariant, modifier = Modifier.width(26.dp))
            }
            }
        }
    }
}

/** Opens the side panel; with [noLyrics], the queue only. */
@Composable
private fun PanelButton(noLyrics: Boolean, onClick: () -> Unit) =
    if (noLyrics) BarButton(LineIcons.Queue, tr("Queue"), onClick = onClick)
    else BarButton(LineIcons.Lyrics, tr("Queue, lyrics and details"), onClick = onClick)

/** Technical quality of the stream in use. */
@Composable
private fun QualityBadge(label: String) {
    Text(
        label, fontSize = TextSize.Small, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
    )
}

/** Icon button of the player bar, with a light round under the pointer. A mode that is off (shuffle, repeat) is dimmed. */
@Composable
internal fun BarButton(
    icon: ImageVector,
    label: String,
    /** Null for a button that is not a mode. */
    active: Boolean? = null,
    enabled: Boolean = true,
    size: Dp = 36.dp,
    iconSize: Dp = 19.dp,
    /** Off for the small buttons of the mini player: its window is too low, the text would cover them. */
    tooltip: Boolean = size >= 32.dp,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // Material 3 fills a mode that is on, instead of dimming the ones that are off.
    val on = Look.material3 && active == true && enabled
    val button = @Composable {
        Box(
            Modifier.size(size).clip(if (on) RoundedCornerShape(size * 0.3f) else CircleShape)
                .background(if (on) colors.secondaryContainer else if (hovered && enabled) colors.hover else Color.Transparent)
                .hoverable(interaction).clickable(enabled = enabled, onClickLabel = label, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, Modifier.size(iconSize), tint = if (on) colors.onSecondaryContainer else colors.onSurface.copy(alpha = if (!enabled) 0.35f else if (active == false && !hovered) 0.6f else 1f))
        }
    }
    if (tooltip) Tooltip(label, button) else button()
}

/**
 * Slim progress bar with a small round handle, as in the mock-up. Drawn on one canvas, so the
 * handle is always centred on the line (the Material slider lays out its track and thumb
 * separately, and the thumb could sit a pixel or two off). Click or drag to seek; the handle
 * grows on hover.
 */
@Composable
fun ThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
    keyStep: Float = 0.05f,
    keyBigStep: Float = keyStep * 5,
    keySnap: Boolean = true,
    fill: Color = MaterialTheme.colorScheme.secondary,
    rail: Color = MaterialTheme.colorScheme.outline,
    /** Position in a track, playing or not: drawn as a wave in the Material 3 look. */
    playing: Boolean? = null,
) {
    val colors = MaterialTheme.colorScheme
    val wave = if (Look.material3 && playing != null) rememberWave(playing && enabled) else null
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val latestChange by androidx.compose.runtime.rememberUpdatedState(onValueChange)
    val latestFinish by androidx.compose.runtime.rememberUpdatedState(onValueChangeFinished)
    val line = if (enabled) fill else colors.onSurfaceVariant
    androidx.compose.foundation.Canvas(
        modifier
            .sliderKeys(value, 0f..1f, keyStep, { latestChange(it) }, { latestFinish?.invoke() }, keyBigStep, enabled, keySnap)
            .height(if (Look.material3) 28.dp else 18.dp).hoverable(interaction, enabled)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                detectTapGestures { latestChange(at(it.x)); latestFinish?.invoke() }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; latestChange(at(it.x)) },
                    onDragEnd = { dragging = false; latestFinish?.invoke() },
                    onDragCancel = { dragging = false; latestFinish?.invoke() },
                ) { change, _ -> change.consume(); latestChange(at(change.position.x)) }
            },
    ) {
        if (Look.material3) {
            val f = value.coerceIn(0f, 1f)
            val (on, off) = if (enabled) colors.primary to colors.secondaryContainer else colors.outline to colors.outlineVariant
            if (wave != null) drawWaveTrack(f, wave, on, off, enabled, dragging) else drawThickTrack(f, on, off, enabled, dragging)
            return@Canvas
        }
        // Whole pixels for the line, so it stays crisp at 100 %, 125 % and 150 % scaling.
        val thickness = kotlin.math.max(2f, kotlin.math.round(3.dp.toPx()))
        val cy = kotlin.math.round(size.height / 2)
        val top = cy - thickness / 2
        val f = value.coerceIn(0f, 1f)
        val radius = (if (hovered || dragging) 7.dp else 6.dp).toPx()
        val x = (radius + f * (size.width - 2 * radius))
        val corner = androidx.compose.ui.geometry.CornerRadius(thickness / 2, thickness / 2)
        drawRoundRect(rail, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, thickness), corner)
        drawRoundRect(line, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(x, thickness), corner)
        if (enabled) drawCircle(line, radius, androidx.compose.ui.geometry.Offset(x, cy))
    }
}

/** Says what the repeat button currently does. */
internal fun repeatLabel(mode: RepeatMode): String = when (mode) {
    RepeatMode.Off -> tr("Repeat")
    RepeatMode.All -> tr("Repeat the queue")
    RepeatMode.One -> tr("Repeat the track once")
}
