package dev.echodesktop.app.ui.player

import dev.echodesktop.app.ui.components.shownCover
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.app.ui.m3.TransportGroup
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.PlayerUiState
import dev.echodesktop.core.playback.RepeatMode
import kotlin.math.roundToInt

/** Player bar of the Material 3 look: the position over the whole width, then one large play button in the middle. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ExpressivePlayerBar(
    player: PlayerController, volume: Int, onVolume: (Int) -> Unit,
    panel: SidePanelTab?, onPanel: (SidePanelTab) -> Unit, effectsOpen: Boolean, onEffects: () -> Unit,
    onOpenArtist: () -> Unit, onOpenNowPlaying: () -> Unit, onMiniPlayer: () -> Unit,
    onDownload: (() -> Unit)?, downloaded: Boolean,
) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.shown
    var seeking by remember { mutableStateOf<Float?>(null) }
    val station = state.isStation
    val duration = if (station) 0L else engine.durationMs ?: track?.duration ?: 0L
    val loading = state.isLoading || engine.isBuffering
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < PLAYER_NARROW_WIDTH
        val compact = maxWidth < 1080.dp
        Column(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 12.dp else 24.dp)) {
            if (station) LiveLine(player, playing = !engine.isPaused, Modifier.padding(top = 4.dp, bottom = 6.dp), height = 24.dp)
            else PositionRow(false, seeking, state.positionMs(engine), duration, { seeking = it }, playing = track != null && !engine.isPaused) {
                seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null
            }
            Row(
                Modifier.fillMaxWidth().height(if (narrow) 64.dp else 80.dp).padding(bottom = if (narrow) 8.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TrackLine(track, state, if (narrow) 48.dp else 60.dp, onOpenNowPlaying, onOpenArtist, Modifier.weight(1f, fill = false))
                    if (state.liked != null && !compact && !station) {
                        BarButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"), size = 44.dp, iconSize = 24.dp) { player.toggleLike() }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!narrow && station) StationHeart(player, state, 44.dp, filled = false)
                    else if (!narrow) BarButton(LineIcons.Shuffle, tr("Shuffle"), active = state.shuffle, size = 44.dp, iconSize = 22.dp) { player.setShuffle(!state.shuffle) }
                    TransportGroup(
                        engine.isPaused, loading, state.canNext, player::previous, player::togglePlay, player::next,
                        height = if (narrow) 40.dp else 56.dp, playWidth = if (narrow) 56.dp else 96.dp, gap = if (narrow) 4.dp else 8.dp,
                    )
                    if (!narrow && station) SleepButton(player, 44.dp, filled = false) else if (!narrow) RepeatButton(state, player)
                }
                Row(
                    if (narrow) Modifier else Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                ) {
                    if (!compact) BarButton(Signs.Equalizer, tr("Audio effects"), size = 44.dp, iconSize = 22.dp, active = effectsOpen.takeIf { it }, onClick = onEffects)
                    if (!narrow && !state.noLyrics) BarButton(Signs.Lyrics, tr("Lyrics"), size = 44.dp, iconSize = 22.dp, active = (panel == SidePanelTab.Lyrics).takeIf { it }) { onPanel(SidePanelTab.Lyrics) }
                    BarButton(if (station) LineIcons.Radio else Signs.Queue, tr(if (station) "Stations" else "Queue"), size = 44.dp, iconSize = 22.dp, active = (panel == SidePanelTab.Queue).takeIf { it }) { onPanel(SidePanelTab.Queue) }
                    if (!compact) BarButton(LineIcons.MiniPlayer, tr("Mini player"), size = 44.dp, iconSize = 22.dp, onClick = onMiniPlayer)
                    MoreMenu(
                        state, player, volume, onVolume, transport = narrow && !station, likeAndDownload = true, trackMix = !station, volumeSlider = narrow,
                        onMiniPlayer = onMiniPlayer, onOpenNowPlaying = onOpenNowPlaying, onDownload = onDownload.takeIf { !station }, downloaded = downloaded,
                    )
                    if (!narrow) {
                        BarButton(if (volume == 0) LineIcons.Mute else LineIcons.Volume, tr("Volume"), size = 40.dp, iconSize = 22.dp) { onVolume(if (volume == 0) 70 else 0) }
                        ThinSlider(
                            value = volume / 100f, onValueChange = { onVolume((it * 100).roundToInt()) },
                            modifier = Modifier.width(if (compact) 64.dp else 88.dp).onPointerEvent(PointerEventType.Scroll) {
                                val dy = it.changes.first().scrollDelta.y
                                onVolume((volume - (dy * 5).toInt()).coerceIn(0, 100))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RepeatButton(state: PlayerUiState, player: PlayerController) = Box {
    BarButton(LineIcons.Repeat, repeatLabel(state.repeat), active = state.repeat != RepeatMode.Off, size = 44.dp, iconSize = 22.dp) {
        player.setRepeat(state.repeat.toggled())
    }
    if (state.repeat == RepeatMode.One) {
        Text("1", fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopEnd).padding(end = 6.dp, top = 2.dp))
    }
}

/** Cover, title and artists; the text of the next track pushes the other one out. */
@Composable
private fun TrackLine(track: Track?, state: PlayerUiState, cover: Dp, onOpen: () -> Unit, onOpenArtist: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val shape = RoundedCornerShape(cover * 0.27f)
        if (track == null) {
            Box(Modifier.size(cover).clip(shape).background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                Icon(LineIcons.Music, null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
            }
        } else {
            Box(Modifier.clickable(onClick = onOpen)) { if (state.isStation) StationArt(state, cover, playing = false, square = true) else Cover(track.shownCover(), cover, shape = shape) }
        }
        AnimatedContent(
            track to state.byline, Modifier.weight(1f, fill = false), contentKey = { (shown, _) -> shown?.let { it.id to it.title } },
            transitionSpec = {
                if (dev.echodesktop.app.energy.EnergySaver.active) fadeIn(Springs.effectsF()).togetherWith(fadeOut(Springs.effectsF()))
                else (slideInVertically(Springs.offset()) { it / 2 } + fadeIn(Springs.effectsF())).togetherWith(slideOutVertically(Springs.offset()) { -it / 2 } + fadeOut(Springs.effectsF()))
            },
        ) { (shown, names) ->
            Column {
                Text(shown?.title ?: tr("Nothing playing"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clickable(enabled = shown != null, onClick = onOpen))
                val error = state.error
                if (error != null) {
                    Text(I18n.message(error), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Detail, color = colors.error)
                } else {
                    val by = names ?: tr("Pick a track to start listening")
                    // A radio has no artist.
                    val quality = state.streamLabel?.takeIf { shown != null && cover > 50.dp }
                    Text(listOfNotNull(by.takeIf { it.isNotBlank() }, quality).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Detail, color = colors.onSurfaceVariant,
                        modifier = Modifier.clickable(enabled = shown != null, onClick = onOpenArtist))
                }
            }
        }
    }
}
