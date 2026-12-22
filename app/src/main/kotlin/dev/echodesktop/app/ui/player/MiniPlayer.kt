package dev.echodesktop.app.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.GlassBackdrop
import dev.echodesktop.app.ui.Tones
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.app.ui.components.onDoubleClick
import dev.echodesktop.core.playback.PlayerController
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Size of the frameless mini player window. */
val MiniPlayerSize = androidx.compose.ui.unit.DpSize(340.dp, 86.dp)

/** Height of the live lyrics strip that opens above the mini player. */
val MiniLyricsHeight = 88.dp

/** Mini player window size, with or without its lyrics strip. */
fun miniPlayerSize(lyrics: Boolean) =
    if (lyrics) MiniPlayerSize.copy(height = MiniPlayerSize.height + MiniLyricsHeight) else MiniPlayerSize

/**
 * Compact always-on-top player (desktop counterpart of Echo's home-screen widgets): a frameless
 * glass strip with the cover, the title, the main bar's transport buttons and a hairline
 * progress bar along the bottom edge. Drag anywhere to move it.
 *
 * Cheap to keep open: nothing animates, the backdrop is the main window's pre-blurred cover
 * bitmap, and only the progress line and the time label read the playback position (200 ms
 * steps), so the rest is never recomposed during playback.
 */
@Composable
fun WindowScope.MiniPlayer(
    player: PlayerController,
    glass: Boolean,
    accent: Color,
    errors: kotlinx.coroutines.flow.Flow<Throwable>,
    /** Live lyrics shown above the strip; null when that view is closed. */
    lyrics: TrackLyrics?,
    onToggleLyrics: () -> Unit,
    onShowMainWindow: () -> Unit,
    /** Double-click on the cover or the title. */
    onOpenNowPlaying: () -> Unit,
    volume: Int,
    onVolume: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val state by player.state.collectAsState()
    // Failures (a like refused because the source needs a login…) are shown in place of the
    // artists for a few seconds: the main window's message bar may be hidden behind other windows.
    var notice by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(errors) {
        errors.collectLatest {
            notice = dev.echodesktop.app.ui.components.errorText(it)
            kotlinx.coroutines.delay(4_000)
            notice = null
        }
    }
    val track = state.loadedTrack ?: state.current?.track
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(if (glass) Tones.Background else colors.surfaceContainerHigh)) {
        if (glass) {
            GlassBackdrop(track?.cover, accent)
            // The pane: a faint light wash with a sheen at the top edge, as on the main window's panels.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f)))))
        }
        WindowDraggableArea(Modifier.fillMaxSize()) {
          Column(Modifier.fillMaxSize()) {
            if (lyrics != null) {
                MiniLyrics(player, lyrics, Modifier.fillMaxWidth().height(MiniLyricsHeight).padding(start = 14.dp, end = 14.dp, top = 10.dp))
            }
            Row(
                Modifier.fillMaxWidth().height(MiniPlayerSize.height).padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                if (track == null) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                        Icon(LineIcons.Music, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                    }
                } else {
                    Cover(track.cover, 64.dp, Modifier.onDoubleClick(action = onOpenNowPlaying), shape = RoundedCornerShape(9.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            track?.title ?: tr("Nothing playing"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = 13.sp, fontWeight = FontWeight(650),
                            modifier = Modifier.weight(1f).onDoubleClick(enabled = track != null, action = onOpenNowPlaying),
                        )
                        BarButton(
                            LineIcons.Lyrics, if (lyrics != null) tr("Hide lyrics") else tr("Show lyrics"),
                            active = lyrics != null, size = 20.dp, iconSize = 12.dp, onClick = onToggleLyrics,
                        )
                        BarButton(LineIcons.OpenWindow, tr("Open the main window"), size = 20.dp, iconSize = 12.dp, onClick = onShowMainWindow)
                        BarButton(LineIcons.Close, tr("Close"), size = 20.dp, iconSize = 12.dp, onClick = onClose)
                    }
                    Text(
                        notice ?: track?.artists?.joinToString(", ") { it.name } ?: tr("Pick a track to start listening"),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp,
                        color = if (notice != null) colors.error else colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        BarButton(LineIcons.Previous, tr("Previous"), size = 28.dp, iconSize = 16.dp) { player.previous() }
                        MiniPlayButton(player)
                        BarButton(LineIcons.Next, tr("Next"), enabled = state.canNext, size = 28.dp, iconSize = 16.dp) { player.next() }
                        if (state.liked != null) {
                            BarButton(
                                if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"),
                                active = state.liked == true, size = 28.dp, iconSize = 16.dp,
                            ) { player.toggleLike() }
                        }
                        MiniVolumeButton(volume, onVolume, glass)
                        Spacer(Modifier.weight(1f))
                        if (state.isLive) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(colors.error))
                            Text(tr("Live"), fontSize = 10.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 5.dp))
                        } else if (track != null) {
                            MiniTime(player)
                        }
                    }
                }
            }
          }
        }
        if (!state.isLive && track != null) {
            MiniProgress(player, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(10.dp).padding(horizontal = 12.dp))
        }
    }
}

/**
 * Live lyrics in a few lines: the line before (dim), the sung line (bright, up to two lines) and
 * the next one. Recomposes only when the sung line changes.
 */
@Composable
private fun MiniLyrics(player: PlayerController, lyrics: TrackLyrics, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val lines = lyrics.lines
    val timed = remember(lines) { lines?.any { it.startTime >= 0 } == true }
    var current by remember(lines) { androidx.compose.runtime.mutableIntStateOf(-1) }
    androidx.compose.runtime.LaunchedEffect(lines, timed) {
        if (lines == null || !timed) return@LaunchedEffect
        player.engineState.map { currentLine(lines, it.positionMs + LEAD_MS) }.distinctUntilChanged().collect { current = it }
    }
    val dim = colors.onSurfaceVariant.copy(alpha = 0.7f)
    Column(modifier, verticalArrangement = Arrangement.Center) {
        when {
            lyrics.loading -> dev.echodesktop.app.ui.components.Spinner(tag = "mini lyrics", size = 16.dp, strokeWidth = 2.dp)
            lines.isNullOrEmpty() -> Text(tr("No lyrics found"), fontSize = 12.sp, color = dim)
            !timed -> {
                Text(tr("These lyrics are not synced"), fontSize = 10.sp, color = dim, maxLines = 1)
                Text(
                    lines.take(3).joinToString("\n") { it.text }, fontSize = 12.sp, color = colors.onSurface,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp,
                )
            }
            else -> {
                val before = lines.getOrNull(current - 1)?.text.orEmpty()
                val sung = if (current < 0) "♪" else lines[current].text.ifBlank { "♪" }
                val after = lines.getOrNull(current + 1)?.text.orEmpty()
                Text(before, fontSize = 11.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    sung, fontSize = 14.sp, fontWeight = FontWeight(650), color = colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
                Text(after, fontSize = 11.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Play / pause in the main bar's style: a light disc with a dark glyph. */
@Composable
private fun MiniPlayButton(player: PlayerController) {
    val colors = MaterialTheme.colorScheme
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    Box(
        Modifier.padding(horizontal = 3.dp).size(30.dp).clip(CircleShape).background(colors.inverseSurface).clickable { player.togglePlay() },
        contentAlignment = Alignment.Center,
    ) {
        when {
            state.isLoading || engine.isBuffering ->
                dev.echodesktop.app.ui.components.Spinner(tag = "mini player", size = 14.dp, strokeWidth = 2.dp, color = colors.inverseOnSurface)
            engine.isPaused -> Icon(LineIcons.Play, tr("Play"), Modifier.size(14.dp), tint = colors.inverseOnSurface)
            else -> Icon(LineIcons.Pause, tr("Pause"), Modifier.size(14.dp), tint = colors.inverseOnSurface)
        }
    }
}

/** "0:09 / 5:21": the only text that follows the position. */
@Composable
private fun MiniTime(player: PlayerController) {
    val engine by player.engineState.collectAsState()
    val duration = engine.durationMs ?: player.state.value.let { (it.loadedTrack ?: it.current?.track)?.duration } ?: 0L
    Text(
        formatDuration(engine.positionMs) + " / " + formatDuration(duration),
        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
    )
}

/** Hairline progress along the bottom edge; thicker on hover, click or drag to seek. */
@Composable
private fun MiniProgress(player: PlayerController, modifier: Modifier) {
    val engine by player.engineState.collectAsState()
    val duration = engine.durationMs ?: player.state.value.let { (it.loadedTrack ?: it.current?.track)?.duration } ?: 0L
    var seeking by remember { mutableStateOf<Float?>(null) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val latestDuration by rememberUpdatedState(duration)
    val colors = MaterialTheme.colorScheme
    val fill = colors.secondary
    val rail = colors.outline
    val value = seeking ?: if (duration > 0) (engine.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Canvas(
        modifier.hoverable(interaction)
            .pointerInput(Unit) {
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                detectTapGestures { if (latestDuration > 0) player.seekTo((at(it.x) * latestDuration).toLong()) }
            }
            .pointerInput(Unit) {
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                detectHorizontalDragGestures(
                    onDragStart = { seeking = at(it.x) },
                    onDragEnd = { seeking?.let { if (latestDuration > 0) player.seekTo((it * latestDuration).toLong()) }; seeking = null },
                    onDragCancel = { seeking = null },
                ) { change, _ -> change.consume(); seeking = at(change.position.x) }
            },
    ) {
        val active = hovered || seeking != null
        val line = kotlin.math.max(2f, kotlin.math.round((if (active) 4.dp else 2.dp).toPx()))
        val top = kotlin.math.round(size.height / 2 - line / 2)
        val corner = CornerRadius(line / 2, line / 2)
        drawRoundRect(rail, Offset(0f, top), Size(size.width, line), corner)
        drawRoundRect(fill, Offset(0f, top), Size(value * size.width, line), corner)
        if (active) drawCircle(fill, 5.dp.toPx(), Offset(value * size.width, top + line / 2))
    }
}
