package dev.echodesktop.app.ui.player

import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.pane
import dev.echodesktop.app.ui.isDark
import dev.echodesktop.app.ui.CoverBackdrop
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.components.LeftToRight
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.ColorScheme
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Tones
import dev.echodesktop.app.ui.WindowsScreen
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.app.ui.components.onDoubleClick
import dev.echodesktop.core.lyrics.LyricBreaks
import dev.echodesktop.core.playback.PlayerController
import dev.brahmkshatriya.echo.common.models.Lyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Size of the frameless mini player window. */
val MiniPlayerSize: androidx.compose.ui.unit.DpSize get() = if (Look.material3) androidx.compose.ui.unit.DpSize(360.dp, 128.dp) else androidx.compose.ui.unit.DpSize(340.dp, 86.dp)

/** Height of the live lyrics strip that opens above the mini player: three lyrics of two rows each, always whole. */
val MiniLyricsHeight = 130.dp

/** Mini player window size, with or without its lyrics strip. */
fun miniPlayerSize(lyrics: Boolean) =
    if (lyrics) MiniPlayerSize.copy(height = MiniPlayerSize.height + MiniLyricsHeight) else MiniPlayerSize

/** Opaque colour under the player strip, also given to the native window (white by default). */
fun miniPaneColor(colors: ColorScheme): Color = if (Look.material3) colors.surfaceContainer else if (colors.isDark) Tones.Background else Tones.LightBackground

/** Hairline around the strip, so that it stands out from the windows behind. */
fun miniEdgeColor(colors: ColorScheme): Color = if (Look.material3) colors.outlineVariant else if (colors.isDark) Color(0xFF3A3D44) else Color(0xFFCDD1D7)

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
    /** The blurred cover as background, as in the main window. */
    showsCover: Boolean,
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
    val colors = MaterialTheme.colorScheme
    // With the lyrics strip the window is transparent: the lines float over the desktop and only
    // the player strip below draws a pane, with its own rounded corners and hairline edge.
    val paneShape = Corners.Pane
    val edge = miniEdgeColor(colors)
    val pane = miniPaneColor(colors)
    // Without lyrics the window is opaque: every pixel is painted, even if it is a little larger than the strip.
    val joined = Look.material3 && lyrics != null
    Column(
        Modifier.fillMaxSize().then(if (joined) Modifier.clip(paneShape).border(1.dp, edge, paneShape) else Modifier)
            .then(if (lyrics == null || joined) Modifier.background(pane) else Modifier),
    ) {
        if (joined) {
            // Material 3: the lines are in a pane of the player, not over the desktop.
            WindowDraggableArea(Modifier.fillMaxWidth().height(MiniLyricsHeight)) {
                Box(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, top = 10.dp).clip(Corners.Card).background(colors.surface)) {
                    MiniLyrics(player, lyrics, null, Modifier.fillMaxSize().padding(horizontal = 14.dp))
                }
            }
        } else if (lyrics != null) {
            WindowDraggableArea(Modifier.fillMaxWidth().height(MiniLyricsHeight)) {
                MiniLyrics(player, lyrics, window, Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 6.dp))
            }
        }
        MiniStrip(
            player, showsCover, notice, lyricsOpen = lyrics != null,
            onToggleLyrics, onShowMainWindow, onOpenNowPlaying, onClose,
            Modifier.then(if (lyrics != null && !joined) Modifier.clip(paneShape).border(1.dp, edge, paneShape) else Modifier).background(pane),
            draggable = { content -> WindowDraggableArea(Modifier.fillMaxSize()) { content() } },
            volumeButton = { MiniVolumeButton(volume, onVolume) },
        )
    }
}

/** The strip itself: cover, title, buttons and progress. What needs the native window is handed over by [MiniPlayer]. */
@Composable
internal fun MiniStrip(
    player: PlayerController,
    showsCover: Boolean,
    notice: String?,
    lyricsOpen: Boolean,
    onToggleLyrics: () -> Unit,
    onShowMainWindow: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    draggable: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    volumeButton: @Composable () -> Unit = {},
) {
    val state by player.state.collectAsState()
    val track = state.loadedTrack ?: state.current?.track
    val colors = MaterialTheme.colorScheme
    if (Look.material3) {
        return ExpressiveMiniStrip(player, notice, lyricsOpen, onToggleLyrics, onShowMainWindow, onOpenNowPlaying, onClose, modifier, draggable, volumeButton)
    }
    Box(
        Modifier.fillMaxWidth().height(MiniPlayerSize.height).then(modifier),
    ) {
        if (showsCover) CoverBackdrop(track?.cover)
        draggable {
            Row(
                Modifier.fillMaxWidth().height(MiniPlayerSize.height).padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                if (track == null) {
                    Box(Modifier.size(64.dp).clip(Corners.Item).background(colors.pane), contentAlignment = Alignment.Center) {
                        Icon(LineIcons.Music, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                    }
                } else {
                    Cover(track.cover, 64.dp, Modifier.onDoubleClick(action = onOpenNowPlaying), shape = Corners.Item)
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            track?.title ?: tr("Nothing playing"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = TextSize.Body, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface,
                            modifier = Modifier.weight(1f).onDoubleClick(enabled = track != null, action = onOpenNowPlaying),
                        )
                        BarButton(
                            LineIcons.Lyrics, if (lyricsOpen) tr("Hide lyrics") else tr("Show lyrics"),
                            size = 20.dp, iconSize = 12.dp, onClick = onToggleLyrics,
                        )
                        BarButton(LineIcons.OpenWindow, tr("Open the main window"), size = 20.dp, iconSize = 12.dp, onClick = onShowMainWindow)
                        BarButton(LineIcons.Close, tr("Close"), size = 20.dp, iconSize = 12.dp, onClick = onClose)
                    }
                    Text(
                        notice ?: track?.artists?.joinToString(", ") { it.name } ?: tr("Pick a track to start listening"),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Small, lineHeight = 16.sp,
                        color = if (notice != null) colors.error else colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(1.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        LeftToRight {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                BarButton(LineIcons.Rewind, tr("Previous"), size = 28.dp, iconSize = 18.dp) { player.previous() }
                                MiniPlayButton(player)
                                BarButton(LineIcons.Forward, tr("Next"), enabled = state.canNext, size = 28.dp, iconSize = 18.dp) { player.next() }
                            }
                        }
                        if (state.liked != null) {
                            BarButton(
                                if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"),
                                size = 28.dp, iconSize = 16.dp,
                            ) { player.toggleLike() }
                        }
                        volumeButton()
                        Spacer(Modifier.weight(1f))
                        if (state.isLive) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(colors.error))
                            Text(tr("Live"), fontSize = TextSize.Small, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 5.dp))
                        } else if (track != null) {
                            MiniTime(player)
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

private const val DARK_TEXT_ABOVE = 0.6f
private const val LIGHT_TEXT_BELOW = 0.45f
private const val BACKDROP_CHECK_MS = 1_000L

/** Dark text over a light screen. Between the two limits nothing changes, so the colour never flickers. */
internal fun darkTextOver(lightness: Float, darkNow: Boolean): Boolean =
    if (darkNow) lightness >= LIGHT_TEXT_BELOW else lightness > DARK_TEXT_ABOVE

/**
 * Opacity of a lyric at [offset] in the strip: full while it fits, gone once a third of it sticks
 * out, so that no line is ever left sliced in half at an edge. Smooth while the list scrolls.
 */
internal fun wholeLineAlpha(offset: Int, size: Int, start: Int, end: Int): Float {
    if (size <= 0) return 1f
    val outside = maxOf(start - offset, offset + size - end, 0)
    return (1f - 3f * outside / size).coerceIn(0f, 1f)
}

/** Text and halo colours of the floating lyrics. */
internal class LyricInk(val text: Color, halo: Color) {
    val shadow = androidx.compose.ui.graphics.Shadow(halo, Offset(0f, 1f), blurRadius = 6f)
}

/**
 * Light text with a dark halo over a dark screen, the opposite over a light one, with a short fade
 * between the two. The screen behind the strip is checked once a second (less in energy saver mode).
 */
@Composable
private fun rememberLyricInk(window: java.awt.Window): LyricInk {
    var dark by remember(window) { mutableStateOf(false) }
    val height = with(androidx.compose.ui.platform.LocalDensity.current) { MiniLyricsHeight.roundToPx() }
    androidx.compose.runtime.LaunchedEffect(window, height) {
        while (WindowsScreen.supported) {
            val lightness = withContext(Dispatchers.IO) { WindowsScreen.lightness(window, height) }
            if (lightness != null) dark = darkTextOver(lightness, dark)
            kotlinx.coroutines.delay(EnergySaver.frameMs(BACKDROP_CHECK_MS))
        }
    }
    val tone by animateFloatAsState(if (dark) 1f else 0f, tween(600))
    return remember(tone) {
        LyricInk(
            text = lerp(Color.White, Tones.Background, tone),
            halo = lerp(Color.Black, Color.White, tone).copy(alpha = 0.85f),
        )
    }
}

/**
 * Live lyrics in a few lines over the desktop. The lines scroll smoothly as in the full player
 * (700 ms ease), the sung line bright and bold, the others fading with distance and towards
 * the strip's edges. Recomposes only when the sung line changes.
 *
 * Lyrics without times cannot follow the voice: they say so, and are scrolled by hand.
 */
@Composable
private fun MiniLyrics(player: PlayerController, lyrics: TrackLyrics, window: java.awt.Window?, modifier: Modifier) {
    // No window: the lines have a background of their own.
    val ink = if (window != null) rememberLyricInk(window) else LyricInk(MaterialTheme.colorScheme.onSurface, Color.Transparent)
    val lines = lyrics.lines
    val timed = remember(lines) { lines?.any { it.startTime >= 0 } == true }
    var current by remember(lines) { androidx.compose.runtime.mutableIntStateOf(-1) }
    androidx.compose.runtime.LaunchedEffect(lines, timed) {
        if (lines == null || !timed) return@LaunchedEffect
        player.engineState.map { currentLine(lines, it.positionMs + LEAD_MS) }.distinctUntilChanged().collect { current = it }
    }
    val dim = ink.text.copy(alpha = 0.6f)
    val small = androidx.compose.ui.text.TextStyle(fontSize = TextSize.Small, color = dim, shadow = ink.shadow)
    when {
        lyrics.loading -> Box(modifier, contentAlignment = Alignment.BottomStart) {
            dev.echodesktop.app.ui.components.Spinner(tag = "mini lyrics", size = 16.dp, strokeWidth = 2.dp, color = ink.text)
        }
        lines.isNullOrEmpty() -> Box(modifier, contentAlignment = Alignment.BottomStart) { Text(tr("No lyrics found"), style = small) }
        else -> MiniLyricLines(lines, current, timed, ink, small, modifier, lyrics.words.takeIf { Look.material3 }, remember(player) { LyricClock(player) })
    }
}

private const val SCROLL_MS = 700
private const val FAST_SCROLL_MS = 200

/** Scroll time towards line [index]: shorter when the next line comes soon, so that the list never lags behind. */
internal fun lyricScrollMs(lines: List<Lyrics.Item>, index: Int): Int {
    val start = lines.getOrNull(index)?.startTime ?: return SCROLL_MS
    val next = lines.getOrNull(index + 1)?.startTime ?: return SCROLL_MS
    return ((next - start) / 2).coerceIn(FAST_SCROLL_MS.toLong(), SCROLL_MS.toLong()).toInt()
}

/** The lines of the strip: the sung one in the middle, always fully visible, its neighbours whole above and below. */
@Composable
internal fun MiniLyricLines(
    lines: List<Lyrics.Item>,
    current: Int,
    timed: Boolean,
    ink: LyricInk,
    small: androidx.compose.ui.text.TextStyle,
    modifier: Modifier,
    words: List<List<Lyrics.Item>>? = null,
    clock: LyricClock? = null,
) {
    val light = if (Look.material3) lyricLight() else null
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var placed by remember(lines) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(lines, current) {
        val target = current.coerceAtLeast(0)
        listState.centerOn(target, animate = placed, durationMs = lyricScrollMs(lines, target))
        placed = true
    }
    androidx.compose.foundation.lazy.LazyColumn(
        modifier,
        state = listState,
        userScrollEnabled = !timed,
        // Room above the first and below the last line so that either can sit in the middle.
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = MiniLyricsHeight / 2),
    ) {
        if (!timed) item { Text(tr("Lyrics not synced: scroll to read"), Modifier.padding(vertical = 2.dp), style = small) }
        val header = if (timed) 0 else 1
        itemsIndexed(lines) { i, line ->
            val sung = timed && i == current
            val distance = if (timed && current >= 0) kotlin.math.abs(i - current) else 1
            val rest = if (timed) (0.7f - 0.15f * (distance - 1)).coerceAtLeast(0.3f) else 0.9f
            val text = line.text.ifBlank { "♪" }
            val style = androidx.compose.ui.text.TextStyle(
                fontSize = 14.sp,
                fontWeight = if (sung) FontWeight(700) else FontWeight(500),
                color = if (light == null) ink.text else if (sung) light.sung else MaterialTheme.colorScheme.onSurfaceVariant,
                shadow = ink.shadow, lineHeight = 18.sp, fontFamily = MaterialTheme.typography.bodyMedium.fontFamily,
            )
            Box(
                // Same size for every line (a scale, not a font change), so heights never jump mid-scroll.
                Modifier.padding(vertical = 2.dp).graphicsLayer {
                    val info = listState.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.index == i + header }
                    // The sung line is never faded, even while it scrolls in.
                    alpha = if (sung) 1f else rest * if (item == null) 1f else {
                        wholeLineAlpha(item.offset, item.size, info.viewportStartOffset, info.viewportEndOffset)
                    }
                    val k = if (sung) 1f else 0.86f
                    scaleX = k
                    scaleY = k
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                },
                contentAlignment = Alignment.CenterStart,
            ) {
                if (LyricBreaks.isBreak(line)) {
                    LyricNotes(line, sung, clock, 26.dp, ink.text.copy(alpha = 0.5f), ink.text, ink.shadow.color)
                    return@Box
                }
                // Bold letters are wider: their room is kept from the start, or a line could take a second row once sung.
                if (!sung) {
                    Text(
                        text, Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics { },
                        style = style.copy(fontWeight = FontWeight(700)), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                var layout by remember(text) { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
                val byWord = if (sung && clock != null && light != null) {
                    Modifier.wordLight(true, remember(line, words) { sungWords(line.text, words?.getOrNull(i).orEmpty()) }, { layout }, clock, light)
                } else Modifier
                Text(text, byWord, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { layout = it })
            }
        }
    }
}

/** Play / pause, a little larger than its neighbours. */
@Composable
private fun MiniPlayButton(player: PlayerController) {
    val colors = MaterialTheme.colorScheme
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    Box(
        Modifier.size(30.dp).clip(CircleShape).clickable { player.togglePlay() },
        contentAlignment = Alignment.Center,
    ) {
        when {
            state.isLoading || engine.isBuffering ->
                dev.echodesktop.app.ui.components.Spinner(tag = "mini player", size = 14.dp, strokeWidth = 2.dp, color = colors.onSurface)
            engine.isPaused -> Icon(LineIcons.Play, tr("Play"), Modifier.size(20.dp), tint = colors.onSurface)
            else -> Icon(LineIcons.Pause, tr("Pause"), Modifier.size(20.dp), tint = colors.onSurface)
        }
    }
}

/** "0:09 / 5:21": the only text that follows the position. */
@Composable
private fun MiniTime(player: PlayerController) {
    val engine by player.engineState.collectAsState()
    val duration = engine.durationMs ?: player.state.value.let { (it.loadedTrack ?: it.current?.track)?.duration } ?: 0L
    Text(
        formatDuration(player.state.value.positionMs(engine)) + " / " + formatDuration(duration),
        fontSize = TextSize.Small, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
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
    val value = seeking ?: if (duration > 0) (player.state.value.positionMs(engine).toFloat() / duration).coerceIn(0f, 1f) else 0f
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
