package dev.echodesktop.app.ui.player

import dev.echodesktop.app.platform.VideoSurface
import dev.echodesktop.app.ui.components.shownCover
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.PageShape
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.nextBeat
import dev.echodesktop.app.ui.components.LeftToRight
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.LocalUiActive
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.VinylSpin
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.app.ui.m3.MorphIconButton
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.app.ui.m3.TransportGroup
import dev.echodesktop.core.playback.PlayerController

/** Full-window player of the Material 3 look: the cover and large buttons on the left, the tab in a rounded pane on the right. */
@Composable
internal fun ExpressiveNowPlaying(
    player: PlayerController, lyrics: @Composable (MutableState<Boolean>) -> Unit, fullScreen: Boolean, onFullScreen: (Boolean) -> Unit,
    onClose: () -> Unit, onOpenArtist: () -> Unit, showVideo: Boolean, shapedCover: Boolean,
) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val item = state.current ?: run { onClose(); return }
    val track = state.shown ?: item.track
    val picker = remember(track.id) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
        BoxWithConstraints(Modifier.fillMaxSize().background(colors.surfaceContainer)) {
            val width = maxWidth
            val columns = width >= 860.dp
            val left = (width * 0.48f).coerceAtMost(900.dp)
            // What the names, the wave and the buttons need under the cover.
            val station = state.isStation
            // The name of a station may take two lines.
            val art = minOf(maxHeight - 72.dp - (if (station) 300.dp else 268.dp), left - 120.dp).coerceIn(0.dp, 720.dp)
            val stacked = columns && art >= 130.dp
            Column(Modifier.fillMaxSize()) {
                Header(width < 620.dp, if (station) player else null, state.noLyrics, { picker.value = true }, fullScreen, onFullScreen, onClose)
                val cover = @Composable { size: Dp ->
                    if (showVideo && state.hasVideo) VideoSurface(player, Modifier.size(size))
                    else if (station) CoverCarousel(player, track.shownCover(), size) { StationArt(state, size, playing = !engine.isPaused && shapedCover) }
                    else CoverCarousel(player, track.shownCover(), size) { MorphingCover(track.shownCover(), size, playing = !engine.isPaused && shapedCover) }
                }
                val panel = @Composable {
                    Box(Modifier.fillMaxSize().clip(PageShape).background(colors.surface).padding(horizontal = if (columns) 24.dp else 8.dp, vertical = 16.dp)) {
                        if (station) StationPanel(player) else when (fullPlayerTab.shownFor(state.noLyrics)) {
                            SidePanelTab.Queue -> QueueList(player)
                            SidePanelTab.Lyrics -> lyrics(picker)
                            SidePanelTab.Info -> TrackDetails(player)
                        }
                    }
                }
                val like = @Composable {
                    if (state.liked != null) MorphIconButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like"), 56.dp, square = state.liked == true) { player.toggleLike() }
                }
                if (columns) {
                    Row(Modifier.weight(1f).padding(end = 16.dp, bottom = 16.dp)) {
                        Column(Modifier.width(left).fillMaxHeight().padding(horizontal = 56.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            if (stacked) { cover(art); Spacer(Modifier.height(16.dp)) }
                            Column(Modifier.width(maxOf(art, 440.dp).coerceAtMost(left - 112.dp))) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    if (!stacked) cover(56.dp)
                                    if (station) StationNames(state, Modifier.weight(1f), large = true)
                                    else {
                                        Names(track.title, state.byline.orEmpty(), onOpenArtist, Modifier.weight(1f), large = true)
                                        like()
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                ExpressiveControls(player)
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) { panel() }
                    }
                } else {
                    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        cover(if (this@BoxWithConstraints.maxHeight < 460.dp) 48.dp else 84.dp)
                        if (station) StationNames(state, Modifier.weight(1f), large = false)
                        else {
                            Names(track.title, state.byline.orEmpty(), onOpenArtist, Modifier.weight(1f), large = false)
                            like()
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) { panel() }
                    Box(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) { ExpressiveControls(player, small = this@BoxWithConstraints.maxHeight < 560.dp || width < 440.dp) }
                }
            }
        }
    }
}

@Composable
private fun Header(narrow: Boolean, /** Plays a station. */ station: PlayerController?, noLyrics: Boolean, onPickLyrics: () -> Unit, fullScreen: Boolean, onFullScreen: (Boolean) -> Unit, onClose: () -> Unit) {
    val shown = fullPlayerTab.shownFor(noLyrics)
    val tabs = @Composable { modifier: Modifier ->
        if (station != null) StationTabs(station, modifier) else Row(modifier, horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
            SidePanelTab.offered(noLyrics).forEach { t -> ChoiceChip(t == shown, { fullPlayerTab = t }, { Text(tr(t.name), Modifier.padding(horizontal = if (narrow) 0.dp else 14.dp), maxLines = 1) }) }
        }
    }
    val right = @Composable {
        if (station == null && shown == SidePanelTab.Lyrics) RoundButton(LineIcons.Search, tr("Choose other lyrics"), size = 48.dp, iconSize = 24.dp, onClick = onPickLyrics)
        RoundButton(
            if (fullScreen) LineIcons.ExitFullScreen else LineIcons.FullScreen, tr(if (fullScreen) "Exit full screen (Esc)" else "Full screen"),
            size = 48.dp, iconSize = 24.dp, onClick = { onFullScreen(!fullScreen) },
        )
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 4.dp else 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val close = @Composable { RoundButton(LineIcons.Down, tr("Close the player (Esc)"), size = 48.dp, iconSize = 28.dp, onClick = onClose) }
        if (narrow) {
            close()
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { tabs(Modifier.horizontalScroll(rememberScrollState())) }
            right()
        } else {
            Box(Modifier.weight(1f)) { close() }
            tabs(Modifier)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { right() }
        }
    }
}

@Composable
private fun Names(title: String, names: String, onOpenArtist: () -> Unit, modifier: Modifier, large: Boolean) = Column(modifier) {
    Text(title, style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (names.isNotEmpty()) {
        Text(names, Modifier.clip(Corners.Item).clickable(onClick = onOpenArtist), style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The cover, cut in a cookie on a second one that turns while music plays, back to a square on pause.
 * A [logo] is laid whole on the turning one instead.
 */
@Composable
internal fun MorphingCover(cover: ImageHolder?, size: Dp, playing: Boolean, logo: Boolean = false, name: String? = null) {
    val t by animateFloatAsState(if (playing) 1f else 0f, Springs.slow())
    val seen = LocalUiActive.current && !EnergySaver.active
    var angle by remember { mutableFloatStateOf(0f) }
    val small = size < 120.dp
    LaunchedEffect(playing, seen) {
        while (playing && seen && !small) {
            nextBeat()
            angle = VinylSpin.turned() * TURN_SPEED % 360f
        }
    }
    val back = MaterialTheme.colorScheme.primaryContainer
    Box(
        Modifier.size(size).then(if (small) Modifier else Modifier.drawBehind {
            // It comes out from behind the cover.
            if (t > 0.01f) {
                val shape = Shapes3.Square.towards(Shapes3.Cookie12, t.coerceIn(0f, 1.1f))
                drawPath(shape.path(Offset(this.size.width / 2, this.size.height / 2), this.size.width / 2 * (0.86f + 0.14f * t), angle * t.coerceIn(0f, 1f)), back)
            }
        }),
        contentAlignment = Alignment.Center,
    ) {
        val shape = remember(t) { Shapes3.Square.towards(Shapes3.Cookie9, t) }
        if (logo) {
            val side = size * (0.94f - 0.26f * t.coerceIn(0f, 1f))
            Cover(cover, side, shape = RoundedCornerShape(side * 0.22f), whole = true, name = name)
        } else Cover(cover, if (small) size else size * (0.94f - 0.06f * t.coerceIn(0f, 1f)), shape = shape)
    }
}

/** One turn in about thirty seconds. */
private const val TURN_SPEED = 0.06f

/** Wave with its times under it, then large buttons. */
@Composable
internal fun ExpressiveControls(player: PlayerController, small: Boolean = false, /** Shuffle and repeat, when they have no other place. */ modes: Boolean = true) {
    val state by player.state.collectAsState()
    if (state.isStation) return StationControls(player, small)
    val engine by player.engineState.collectAsState()
    val track = state.loadedTrack ?: state.current?.track
    val duration = engine.durationMs ?: track?.duration ?: 0L
    var seeking by remember { mutableStateOf<Float?>(null) }
    val position = seeking?.let { (it * duration).toLong() } ?: state.positionMs(engine)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    LeftToRight {
        Column(Modifier.fillMaxWidth()) {
            ThinSlider(
                value = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { seeking = it },
                modifier = Modifier.fillMaxWidth(),
                onValueChangeFinished = { seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null },
                enabled = duration > 0,
                // Arrows: 5 s, Shift/Page: 30 s.
                keyStep = if (duration > 0) 5_000f / duration else 0.05f,
                keyBigStep = if (duration > 0) 30_000f / duration else 0.25f,
                keySnap = false,
                playing = !engine.isPaused,
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration(position), Modifier.weight(1f), fontSize = TextSize.Small, color = muted)
                Text(
                    if (duration <= 0) formatDuration(0) else "-" + formatDuration((duration - position).coerceAtLeast(0)),
                    fontSize = TextSize.Small, color = muted,
                )
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = if (small) 4.dp else 14.dp), contentAlignment = Alignment.Center) {
                // Two small buttons, two round ones and the wide one share the width.
                val height = if (small) 48.dp else ((maxWidth - (if (modes) 120.dp else 16.dp)) / 4.4f).coerceIn(48.dp, if (modes) 80.dp else 84.dp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (modes) BarButton(LineIcons.Shuffle, tr("Shuffle"), active = state.shuffle, size = 44.dp, iconSize = 24.dp) { player.setShuffle(!state.shuffle) }
                    TransportGroup(
                        engine.isPaused, state.isLoading || engine.isBuffering, state.canNext, player::previous, player::togglePlay, player::next,
                        height = height, playWidth = height * 2.4f, tag = "now playing",
                    )
                    if (modes) RepeatButton(state, player)
                }
            }
        }
    }
}
