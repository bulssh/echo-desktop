package dev.echodesktop.app.ui.player

import dev.echodesktop.app.ui.components.shownCover
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.onDoubleClick
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.TransportGroup
import dev.echodesktop.core.playback.PlayerController

/** Strip of the mini player in the Material 3 look: shaped cover, wide play button and the wave at the bottom. */
@Composable
internal fun ExpressiveMiniStrip(
    player: PlayerController, notice: String?, lyricsOpen: Boolean, onToggleLyrics: () -> Unit, onShowMainWindow: () -> Unit, onOpenNowPlaying: () -> Unit,
    onClose: () -> Unit, modifier: Modifier, draggable: @Composable (@Composable () -> Unit) -> Unit, volumeButton: @Composable () -> Unit,
) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.loadedTrack ?: state.current?.track
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(MiniPlayerSize.height).then(modifier)) {
        draggable {
            // The area that moves the window stretches what it holds: the row keeps its own height in this box.
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().height(MiniPlayerSize.height - 28.dp).padding(start = 12.dp, end = 10.dp, top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (track == null) {
                        Box(Modifier.size(80.dp).clip(Corners.Card).background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                            Icon(LineIcons.Music, null, Modifier.size(28.dp), tint = colors.onSurfaceVariant)
                        }
                    } else {
                        Box(Modifier.onDoubleClick(action = onOpenNowPlaying)) { MorphingCover(track.shownCover(), 80.dp, playing = !engine.isPaused) }
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                track?.title ?: tr("Nothing playing"), Modifier.weight(1f).onDoubleClick(enabled = track != null, action = onOpenNowPlaying),
                                style = MaterialTheme.typography.titleSmall, lineHeight = 20.sp, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (!state.isStation) BarButton(Signs.Lyrics, if (lyricsOpen) tr("Hide lyrics") else tr("Show lyrics"), active = lyricsOpen.takeIf { it }, size = 24.dp, iconSize = 15.dp, onClick = onToggleLyrics)
                            BarButton(LineIcons.OpenWindow, tr("Open the main window"), size = 24.dp, iconSize = 15.dp, onClick = onShowMainWindow)
                            BarButton(LineIcons.Close, tr("Close"), size = 24.dp, iconSize = 15.dp, onClick = onClose)
                        }
                        Text(
                            notice ?: track?.artists?.joinToString(", ") { it.name } ?: tr("Pick a track to start listening"), fontSize = TextSize.Small, lineHeight = 16.sp,
                            color = if (notice != null) colors.error else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TransportGroup(
                                engine.isPaused, state.isLoading || engine.isBuffering, state.canNext, player::previous, player::togglePlay, player::next,
                                height = 36.dp, playWidth = 60.dp, gap = 4.dp, tag = "mini player", tooltip = false,
                            )
                            Spacer(Modifier.weight(1f))
                            if (state.liked != null) {
                                BarButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"), size = 28.dp, iconSize = 18.dp) { player.toggleLike() }
                            }
                            volumeButton()
                        }
                    }
                }
            }
        }
        if (state.isLive) {
            Text(tr("Live"), Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), fontSize = TextSize.Small, color = colors.onSurfaceVariant)
        } else if (track != null) {
            val duration = engine.durationMs ?: track.duration ?: 0L
            var seeking by remember { mutableStateOf<Float?>(null) }
            ThinSlider(
                value = seeking ?: if (duration > 0) (state.positionMs(engine).toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { seeking = it }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp),
                onValueChangeFinished = { seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null }, enabled = duration > 0,
                keyStep = if (duration > 0) 5_000f / duration else 0.05f, keyBigStep = if (duration > 0) 30_000f / duration else 0.25f, keySnap = false,
                playing = !engine.isPaused,
            )
        }
    }
}
