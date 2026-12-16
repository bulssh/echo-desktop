package dev.echodesktop.app.ui.player

import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import dev.echodesktop.app.ui.Tones
import dev.echodesktop.app.ui.components.LineIcons
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import dev.echodesktop.core.playback.RepeatMode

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
) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    // The bar stays visible with an empty state, so the layout never jumps when playback starts.
    val track = state.loadedTrack ?: state.current?.track
    var seeking by remember { mutableStateOf<Float?>(null) }
    val duration = if (state.isLive) 0L else engine.durationMs ?: track?.duration ?: 0L

    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // Below ~1000 dp the secondary buttons and the volume slider make room for the transport.
    val compact = maxWidth < 1000.dp
    Column(Modifier.fillMaxWidth().background(if (dark) Tones.PlayerBar else colors.surfaceContainerLow)) {
        HorizontalDivider(color = if (dark) Tones.PlayerLine else colors.outlineVariant)
        Row(
            Modifier.fillMaxWidth().height(88.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Left: cover, title and artists, like.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (track == null) {
                    Box(Modifier.size(54.dp).clip(RoundedCornerShape(5.dp)).background(colors.surfaceContainer), contentAlignment = Alignment.Center) {
                        Icon(LineIcons.Music, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(tr("Nothing playing"), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight(650))
                        Text(tr("Pick a track to start listening"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = 11.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
                    }
                } else {
                Cover(track.cover, 54.dp, Modifier.clickable(onClick = onOpenNowPlaying), shape = RoundedCornerShape(5.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight(650),
                            modifier = Modifier.weight(1f, fill = false).clickable(onClick = onOpenNowPlaying))
                        state.streamLabel?.let { QualityBadge(it) }
                    }
                    Text(track.artists.joinToString(", ") { it.name }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = 11.sp, color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 3.dp).clickable(onClick = onOpenArtist))
                    state.error?.let {
                        Text(tr(it), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = colors.error)
                    }
                }
                if (state.liked != null) {
                    BarButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"), active = state.liked == true) { player.toggleLike() }
                }
                }
            }
            // Centre: transport and position.
            Column(Modifier.weight(1.35f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BarButton(LineIcons.Shuffle, tr("Shuffle"), active = state.shuffle) { player.setShuffle(!state.shuffle) }
                    BarButton(LineIcons.Previous, tr("Previous")) { player.previous() }
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(colors.inverseSurface).clickable { player.togglePlay() },
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            state.isLoading || engine.isBuffering ->
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.inverseOnSurface)
                            engine.isPaused -> Icon(LineIcons.Play, tr("Play"), Modifier.size(18.dp), tint = colors.inverseOnSurface)
                            else -> Icon(LineIcons.Pause, tr("Pause"), Modifier.size(18.dp), tint = colors.inverseOnSurface)
                        }
                    }
                    BarButton(LineIcons.Next, tr("Next"), enabled = state.canNext) { player.next() }
                    Box {
                        BarButton(LineIcons.Repeat, tr("Repeat"), active = state.repeat != RepeatMode.Off) {
                            player.setRepeat(when (state.repeat) { RepeatMode.Off -> RepeatMode.All; RepeatMode.All -> RepeatMode.One; RepeatMode.One -> RepeatMode.Off })
                        }
                        if (state.repeat == RepeatMode.One) {
                            Text("1", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = colors.primary, modifier = Modifier.align(Alignment.TopEnd))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.isLive) {
                        Spacer(Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(colors.error))
                            Text(tr("Live"), fontSize = 11.sp, color = colors.onSurfaceVariant)
                        }
                        Spacer(Modifier.weight(1f))
                    } else {
                        val position = seeking?.let { (it * duration).toLong() } ?: engine.positionMs
                        Text(formatDuration(position), fontSize = 10.sp, color = colors.onSurfaceVariant, modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
                        ThinSlider(
                            value = seeking ?: if (duration > 0) (engine.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                            onValueChange = { seeking = it },
                            onValueChangeFinished = { seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null },
                            enabled = duration > 0,
                            modifier = Modifier.weight(1f),
                        )
                        Text(formatDuration(duration), fontSize = 10.sp, color = colors.onSurfaceVariant, modifier = Modifier.width(40.dp))
                    }
                }
            }
            // Right: mini player, queue and lyrics panel, volume.
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (!compact) BarButton(LineIcons.MiniPlayer, tr("Mini player")) { onMiniPlayer() }
                BarButton(LineIcons.Lyrics, tr("Queue, lyrics and details")) { onToggleQueue() }
                if (!compact) BarButton(LineIcons.Expand, tr("Full screen player (F11)")) { onOpenNowPlaying() }
                BarButton(if (volume == 0) LineIcons.Mute else LineIcons.Volume, tr("Volume")) { onVolume(if (volume == 0) 70 else 0) }
                if (!compact) ThinSlider(
                    value = volume / 100f, onValueChange = { onVolume((it * 100).toInt()) },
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

/** Technical quality of the stream in use: lossless in green, lossy bitrates in grey. */
@Composable
private fun QualityBadge(label: String) {
    val colors = MaterialTheme.colorScheme
    val lossless = listOf("FLAC", "ALAC", "WAV", "AIFF", "LOSSLESS", "HI-RES", "HIRES").any { label.uppercase().contains(it) }
    val tint = if (lossless) Tones.Green else colors.onSurfaceVariant
    Text(
        label, fontSize = 9.sp, fontWeight = FontWeight(700), color = tint, maxLines = 1, letterSpacing = 0.4.sp,
        modifier = Modifier.border(1.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(3.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** Round icon button of the player bar; the accent colour marks an active mode. */
@Composable
private fun BarButton(icon: ImageVector, label: String, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier.size(32.dp).clip(CircleShape).hoverable(interaction).clickable(enabled = enabled, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(19.dp), tint = when {
            !enabled -> colors.onSurfaceVariant.copy(alpha = 0.35f)
            active -> colors.primary
            hovered -> colors.onSurface
            else -> colors.onSurfaceVariant
        })
    }
}

/** Slim progress bar with a small round handle, as in the mock-up. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Slider(
        value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished, enabled = enabled,
        modifier = modifier.height(18.dp), interactionSource = interaction,
        thumb = {
            Box(Modifier.size(12.dp).clip(CircleShape).background(if (enabled) colors.secondary else colors.onSurfaceVariant))
        },
        track = { st ->
            val fraction = ((st.value - st.valueRange.start) / (st.valueRange.endInclusive - st.valueRange.start)).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(colors.outline)) {
                Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(if (enabled) colors.secondary else colors.onSurfaceVariant))
            }
        },
    )
}
