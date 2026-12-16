package dev.echodesktop.app.ui.player

import dev.echodesktop.app.i18n.tr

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
    val item = state.current ?: return
    val track = state.loadedTrack ?: item.track
    var seeking by remember { mutableStateOf<Float?>(null) }
    val duration = if (state.isLive) 0L else engine.durationMs ?: track.duration ?: 0L

    Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth()) {
            Slider(
                value = seeking ?: if (duration > 0) (engine.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { seeking = it },
                onValueChangeFinished = { seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null },
                modifier = Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 8.dp),
                enabled = duration > 0,
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(track.cover, 56.dp, Modifier.clickable(onClick = onOpenNowPlaying))
                    Column(Modifier.weight(1f)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text(track.artists.joinToString(", ") { it.name }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable(onClick = onOpenArtist))
                        state.error?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                    }
                    if (state.liked != null) {
                        IconButton(onClick = { player.toggleLike() }) {
                            Icon(if (state.liked == true) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like")
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { player.setShuffle(!state.shuffle) }) {
                        Text(tr("Shuffle"), color = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { player.previous() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous") }
                    FilledIconButton(onClick = { player.togglePlay() }) {
                        when {
                            state.isLoading || engine.isBuffering -> CircularProgressIndicator(Modifier.width(20.dp), strokeWidth = 2.dp)
                            engine.isPaused -> Icon(Icons.Default.PlayArrow, "Play")
                            else -> Text("❚❚", fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = { player.next() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next") }
                    TextButton(onClick = {
                        player.setRepeat(when (state.repeat) { RepeatMode.Off -> RepeatMode.All; RepeatMode.All -> RepeatMode.One; RepeatMode.One -> RepeatMode.Off })
                    }) {
                        Icon(Icons.Default.Refresh, null, tint = if (state.repeat == RepeatMode.Off) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                        if (state.repeat == RepeatMode.One) Text("1")
                    }
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (state.isLive) tr("Live") else "${formatDuration(engine.positionMs)} / ${formatDuration(duration)}", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = volume / 100f, onValueChange = { onVolume((it * 100).toInt()) },
                        modifier = Modifier.width(120.dp).padding(horizontal = 8.dp).onPointerEvent(PointerEventType.Scroll) {
                            val dy = it.changes.first().scrollDelta.y
                            onVolume((volume - (dy * 5).toInt()).coerceIn(0, 100))
                        },
                    )
                    TextButton(onClick = onMiniPlayer) { Text(tr("Mini")) }
                    IconButton(onClick = onToggleQueue) { Icon(Icons.AutoMirrored.Filled.List, "Queue, lyrics and details") }
                }
            }
        }
    }
}
