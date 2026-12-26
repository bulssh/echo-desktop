package dev.echodesktop.app.ui.player

import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.Corners
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.ThemeMode
import dev.echodesktop.app.ui.ThemeSettings
import dev.echodesktop.app.ui.Tones
import dev.echodesktop.app.ui.colorScheme
import dev.echodesktop.app.ui.components.BlurredBackdrop
import dev.echodesktop.app.ui.components.BlurredCovers
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.CoverPictures
import dev.echodesktop.app.ui.components.LeftToRight
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.Spinner
import dev.echodesktop.app.ui.components.Tooltip
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.RepeatMode
import kotlin.math.abs

/** Tab shown on the right of the full player; kept while Echo runs, so that it opens as it was left. */
internal var fullPlayerTab by mutableStateOf(SidePanelTab.Lyrics)

/**
 * Full-window player: one background coloured by the cover, the cover and the controls on the
 * left, the lyrics (or the queue, or the details) on the right, straight on that background.
 */
@Composable
fun NowPlaying(
    player: PlayerController,
    /** Background in the colours of the cover; off, it stays dark with a hint of them. */
    dynamicColors: Boolean,
    /** Lyrics without a background of their own; the state opens the choice of other lyrics. */
    lyrics: @Composable (picker: MutableState<Boolean>) -> Unit,
    fullScreen: Boolean,
    onFullScreen: (Boolean) -> Unit,
    onClose: () -> Unit,
    onOpenArtist: () -> Unit,
    showVideo: Boolean = false,
    /** Cookie shape of the cover while music plays (Material 3). */
    shapedCover: Boolean = true,
) {
    if (Look.material3) return ExpressiveNowPlaying(player, lyrics, fullScreen, onFullScreen, onClose, onOpenArtist, showVideo, shapedCover)
    val state by player.state.collectAsState()
    val item = state.current ?: run { onClose(); return }
    val track = state.shown ?: item.track
    val picker = remember(track.id) { mutableStateOf(false) }
    OverCover {
        Box(Modifier.fillMaxSize().background(Tones.Background)) {
            PlayerBackdrop(track.shownCover(), dynamicColors)
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val layout = playerLayout(maxWidth, maxHeight)
                val narrowHeader = maxWidth < HEADER_NARROW_WIDTH
                Column(Modifier.fillMaxSize()) {
                    PlayerHeader(
                        from = if (state.trackMix) "TrackMix" else item.context?.title,
                        narrow = narrowHeader,
                        noLyrics = state.noLyrics,
                        onPickLyrics = { picker.value = true },
                        fullScreen, onFullScreen, onClose,
                    )
                    val cover = @Composable {
                        if (showVideo && state.hasVideo) VideoSurface(player, Modifier.size(layout.cover))
                        else CoverCarousel(player, track.shownCover(), layout.cover)
                    }
                    val panel = @Composable {
                        when (fullPlayerTab.shownFor(state.noLyrics)) {
                            SidePanelTab.Queue -> QueueList(player)
                            SidePanelTab.Lyrics -> lyrics(picker)
                            SidePanelTab.Info -> TrackDetails(player)
                        }
                    }
                    if (layout.columns) {
                        Row(Modifier.weight(1f).padding(start = layout.margin, end = layout.margin, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(layout.margin)) {
                            Column(Modifier.weight(5f).fillMaxHeight(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                if (layout.stacked) {
                                    cover()
                                    Spacer(Modifier.height(20.dp))
                                    TrackNames(track, state.byline, centred = true, onOpenArtist)
                                } else {
                                    CoverAndNames(cover) { TrackNames(track, state.byline, centred = false, onOpenArtist) }
                                }
                                Spacer(Modifier.height(if (layout.stacked) 14.dp else 4.dp))
                                Box(Modifier.width(maxOf(layout.cover, MIN_CONTROLS_WIDTH))) { PlayerControls(player) }
                            }
                            Box(Modifier.weight(7f).fillMaxHeight()) { panel() }
                        }
                    } else {
                        Column(Modifier.weight(1f).padding(start = 20.dp, end = 20.dp, bottom = 10.dp)) {
                            CoverAndNames(cover) { TrackNames(track, state.byline, centred = false, onOpenArtist) }
                            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp)) { panel() }
                            PlayerControls(player)
                        }
                    }
                }
            }
        }
    }
}

/** Sizes of the full player for a window: two columns when it is wide, one otherwise. */
internal data class PlayerLayout(
    val columns: Boolean,
    /** Large cover above the names; otherwise a small one beside them. */
    val stacked: Boolean,
    val cover: Dp,
    val margin: Dp,
)

internal fun playerLayout(width: Dp, height: Dp): PlayerLayout {
    val columns = width >= COLUMNS_WIDTH
    val margin = (width * 0.065f).coerceAtMost(120.dp)
    // What the header, the names and the controls need around the cover.
    val room = height - 250.dp
    val column = (width - margin * 3) * (5f / 12f)
    val large = minOf(height * 0.46f, room, column).coerceAtMost(520.dp)
    val stacked = columns && large >= 140.dp
    val cover = when {
        stacked -> large
        height < 460.dp -> 48.dp
        else -> 72.dp
    }
    return PlayerLayout(columns, stacked, cover, margin)
}

/** From this width the lyrics sit beside the cover. */
private val COLUMNS_WIDTH = 860.dp

/** Below this width the header only keeps its buttons. */
private val HEADER_NARROW_WIDTH = 620.dp

/** The controls stay usable under a small cover. */
private val MIN_CONTROLS_WIDTH = 280.dp

/** Colours of the dark theme over a [PlayerBackdrop], whatever the theme of the application: it is always dark enough for them. */
@Composable
internal fun OverCover(content: @Composable () -> Unit) {
    if (Look.material3) return CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
    MaterialTheme(colorScheme = remember { colorScheme(ThemeSettings(ThemeMode.Dark), systemDark = true) }) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}

/** Extra darkening for a cover of this average [luminance], so that white text stays readable on a pale one. */
internal fun extraShade(luminance: Float): Float = ((luminance - 0.22f) * 0.7f).coerceIn(0f, 0.32f)

/** The cover, very blurred, under a veil light enough to keep its colours. */
@Composable
internal fun PlayerBackdrop(cover: ImageHolder?, dynamicColors: Boolean) {
    if (Look.material3) return Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
    var luminance by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(cover) { luminance = BlurredCovers.luminance(cover) ?: 0f }
    BlurredBackdrop(cover, Modifier.fillMaxSize(), alpha = if (dynamicColors) 1f else 0.3f, saturation = if (dynamicColors) 1.25f else 1f)
    val shade = extraShade(luminance)
    val brush = remember(shade) {
        Brush.linearGradient(listOf(0.34f, 0.52f, 0.8f).map { Color(0xFF0C0C10).copy(alpha = (it + shade).coerceAtMost(0.86f)) })
    }
    Box(Modifier.fillMaxSize().background(brush))
}

/** Close button, tabs in the centre, lyrics search and full screen. */
@Composable
private fun PlayerHeader(
    from: String?,
    narrow: Boolean,
    noLyrics: Boolean,
    onPickLyrics: () -> Unit,
    fullScreen: Boolean,
    onFullScreen: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 6.dp else 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val close = @Composable { GlassButton(LineIcons.Down, tr("Close the player (Esc)"), onClick = onClose) }
        val right = @Composable {
            if (fullPlayerTab.shownFor(noLyrics) == SidePanelTab.Lyrics) GlassButton(LineIcons.Search, tr("Choose other lyrics"), onClick = onPickLyrics)
            GlassButton(
                if (fullScreen) LineIcons.ExitFullScreen else LineIcons.FullScreen,
                tr(if (fullScreen) "Exit full screen (Esc)" else "Full screen"), onClick = { onFullScreen(!fullScreen) },
            )
        }
        if (narrow) {
            close()
            // Long words of some languages: the tabs scroll rather than push the buttons out.
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { PlayerTabs(noLyrics, 12.dp, Modifier.horizontalScroll(rememberScrollState())) }
            right()
        } else {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                close()
                from?.let {
                    Text(tr("Playing from {}", it), Modifier.padding(horizontal = 8.dp), fontSize = TextSize.Detail, color = Color.White.copy(alpha = 0.8f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PlayerTabs(noLyrics, 18.dp)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { right() }
        }
    }
}

@Composable
private fun PlayerTabs(noLyrics: Boolean, padding: Dp, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SidePanelTab.offered(noLyrics).forEach { tab ->
            val selected = tab == fullPlayerTab.shownFor(noLyrics)
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            Box(
                Modifier.height(40.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = if (selected) 0.2f else if (hovered) 0.1f else 0f))
                    .hoverable(interaction)
                    .selectable(selected, role = Role.Tab) { fullPlayerTab = tab }
                    .padding(horizontal = padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(tr(tab.name), fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = if (selected) 1f else 0.82f), maxLines = 1)
            }
        }
    }
}

/** Round button on the coloured background: no shape until the pointer is over it. */
@Composable
private fun GlassButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
    /** Off for a mode that is not in use (shuffle, repeat). */
    lit: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(modifier) { Tooltip(label) {
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(Color.White.copy(alpha = if (hovered && enabled) 0.12f else 0f))
                .hoverable(interaction)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, Modifier.size(iconSize), tint = Color.White.copy(alpha = if (!enabled) 0.35f else if (lit || hovered) 1f else 0.6f))
        }
    } }
}

@Composable
private fun CoverAndNames(cover: @Composable () -> Unit, names: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        cover()
        Box(Modifier.weight(1f)) { names() }
    }
}

@Composable
private fun TrackNames(track: Track, byline: String?, centred: Boolean, onOpenArtist: () -> Unit) {
    val align = if (centred) TextAlign.Center else TextAlign.Start
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
        Text(track.title, fontSize = TextSize.Section, lineHeight = 26.sp, fontWeight = FontWeight.Bold, textAlign = align,
            maxLines = if (centred) 2 else 1, overflow = TextOverflow.Ellipsis)
        val names = listOfNotNull(byline?.ifBlank { null }, track.album?.title).joinToString(" — ")
        if (names.isNotEmpty()) {
            Text(names, Modifier.clip(Corners.Item).clickable(onClick = onOpenArtist), fontSize = TextSize.Body, lineHeight = 20.sp,
                color = Color.White.copy(alpha = 0.82f), textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Canvas whose native window is lent to the media engine while it exists. */
private class VideoCanvas(private val player: PlayerController) : java.awt.Canvas() {
    init { background = java.awt.Color.BLACK }

    override fun addNotify() {
        super.addNotify()
        runCatching { player.setVideoWindow(com.sun.jna.Native.getComponentID(this)) }
    }

    override fun removeNotify() {
        // Detach before the window is destroyed.
        runCatching { player.setVideoWindow(null) }
        super.removeNotify()
    }
}

/** Video of the current stream, drawn by libmpv in a native child window. */
@Composable
internal fun VideoSurface(player: PlayerController, modifier: Modifier) {
    androidx.compose.ui.awt.SwingPanel(
        factory = { VideoCanvas(player) },
        modifier = modifier,
    )
}

/** Horizontal scroll distance (trackpad two-finger swipe) that changes the track. */
private const val SWIPE_TRACK_THRESHOLD = 14f

/**
 * Large cover of the full player.
 * - Two-finger horizontal swipe (or Shift + wheel) changes the track, the cover follows the fingers.
 * - Pinch on a precision touchpad (sent by Windows as Ctrl + wheel) zooms the cover; double-click resets.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CoverCarousel(
    player: PlayerController, cover: ImageHolder?, size: androidx.compose.ui.unit.Dp,
    picture: @Composable () -> Unit = { Cover(cover, size, shape = Corners.Item) },
) {
    var swipe by remember { mutableFloatStateOf(0f) }
    var zoom by remember(cover) { mutableFloatStateOf(1f) }
    val shown by animateFloatAsState(swipe * 6f)
    Box(
        (if (Look.material3) Modifier else Modifier.shadow(if (size > 100.dp) 18.dp else 4.dp, Corners.Item))
            .onPointerEvent(PointerEventType.Scroll) { e ->
                val c = e.changes.firstOrNull() ?: return@onPointerEvent
                val dx = c.scrollDelta.x
                val dy = c.scrollDelta.y
                when {
                    e.keyboardModifiers.isCtrlPressed -> { zoom = (zoom * (1f - dy * 0.1f)).coerceIn(1f, 3f); c.consume() }
                    abs(dx) > abs(dy) -> {
                        swipe += dx
                        c.consume()
                        when {
                            swipe > SWIPE_TRACK_THRESHOLD -> { player.next(); swipe = 0f }
                            swipe < -SWIPE_TRACK_THRESHOLD -> { player.previous(); swipe = 0f }
                        }
                    }
                    else -> swipe = 0f
                }
            }
            .onPointerEvent(PointerEventType.Exit) { swipe = 0f }
            .pointerInput(cover) { detectTapGestures(onDoubleTap = { zoom = 1f }) }
            .graphicsLayer {
                translationX = -shown
                alpha = 1f - (abs(shown) / 400f).coerceAtMost(0.5f)
                scaleX = zoom
                scaleY = zoom
            },
    ) {
        picture()
    }
}

/** Position and playback buttons of the full player and of the full-screen lyrics, white on their background. */
@Composable
internal fun PlayerControls(player: PlayerController) {
    if (Look.material3) return ExpressiveControls(player)
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.loadedTrack ?: state.current?.track
    val duration = if (state.isLive) 0L else engine.durationMs ?: track?.duration ?: 0L
    var seeking by remember { mutableStateOf<Float?>(null) }
    val position = seeking?.let { (it * duration).toLong() } ?: state.positionMs(engine)
    LeftToRight {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Time(formatDuration(position), TextAlign.Start)
                ThinSlider(
                    value = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    onValueChange = { seeking = it },
                    modifier = Modifier.weight(1f),
                    onValueChangeFinished = { seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null },
                    enabled = duration > 0,
                    // Arrows: 5 s, Shift/Page: 30 s.
                    keyStep = if (duration > 0) 5_000f / duration else 0.05f,
                    keyBigStep = if (duration > 0) 30_000f / duration else 0.25f,
                    keySnap = false,
                    fill = Color.White,
                    rail = Color.White.copy(alpha = 0.3f),
                )
                Time(
                    when {
                        state.isLive -> tr("Live")
                        duration <= 0 -> formatDuration(0)
                        else -> "-" + formatDuration((duration - position).coerceAtLeast(0))
                    },
                    TextAlign.End,
                )
            }
            Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                GlassButton(LineIcons.Shuffle, tr("Shuffle"), Modifier.align(Alignment.CenterStart), lit = state.shuffle) { player.setShuffle(!state.shuffle) }
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    GlassButton(LineIcons.Rewind, tr("Previous"), iconSize = 24.dp) { player.previous() }
                    if (state.isLoading || engine.isBuffering) {
                        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { Spinner(tag = "now playing", size = 24.dp, strokeWidth = 2.dp, color = Color.White) }
                    } else {
                        GlassButton(
                            if (engine.isPaused) LineIcons.Play else LineIcons.Pause, tr(if (engine.isPaused) "Play" else "Pause"),
                            size = 52.dp, iconSize = 34.dp,
                        ) { player.togglePlay() }
                    }
                    GlassButton(LineIcons.Forward, tr("Next"), iconSize = 24.dp, enabled = state.canNext) { player.next() }
                }
                Row(Modifier.align(Alignment.CenterEnd)) {
                    Box {
                        GlassButton(LineIcons.Repeat, repeatLabel(state.repeat), lit = state.repeat != RepeatMode.Off) { player.setRepeat(state.repeat.toggled()) }
                        if (state.repeat == RepeatMode.One) {
                            Text("1", Modifier.align(Alignment.TopEnd).padding(end = 6.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                    if (state.liked != null) {
                        GlassButton(if (state.liked == true) LineIcons.HeartFilled else LineIcons.Heart, tr("Like")) { player.toggleLike() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Time(text: String, align: TextAlign) {
    Text(text, Modifier.width(46.dp), fontSize = TextSize.Small, color = Color.White.copy(alpha = 0.85f), textAlign = align, maxLines = 1)
}

/** Extracts an accent colour from cover art (average of saturated pixels). */
object Palette {
    /** Accent of a cover in black, white and greys. */
    val Neutral = Color(0xFF808080)

    /** Below this part of coloured pixels, a cover counts as one without colour: a small logo does not tint the window. */
    private const val COLOURED = 0.04f

    private val cache = object : LinkedHashMap<String, Color>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > 64
    }

    /** Null when the cover cannot be read, and in the Light look when it has no colour. */
    suspend fun dominant(image: ImageHolder?): Color? {
        val key = CoverPictures.key(image) ?: return null
        synchronized(cache) { cache[key] }?.let { return it }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { CoverPictures.read(image)?.let { fromPixels(it, neutral = Look.material3) } }
                .getOrNull()?.also { c -> synchronized(cache) { cache[key] = c } }
        }
    }

    /** With [neutral], a cover without colour gives [Neutral] instead of null. */
    fun fromPixels(img: java.awt.image.BufferedImage, neutral: Boolean = false): Color? {
        var r = 0L; var g = 0L; var b = 0L; var n = 0; var seen = 0
        val stepX = (img.width / 32).coerceAtLeast(1)
        val stepY = (img.height / 32).coerceAtLeast(1)
        for (y in 0 until img.height step stepY) for (x in 0 until img.width step stepX) {
            val rgb = img.getRGB(x, y)
            if (rgb ushr 24 >= 128) seen++
            val pr = rgb shr 16 and 0xFF; val pg = rgb shr 8 and 0xFF; val pb = rgb and 0xFF
            val max = maxOf(pr, pg, pb); val min = minOf(pr, pg, pb)
            if (max < 40 || max - min < 30) continue // skip dark and grey pixels
            r += pr; g += pg; b += pb; n++
        }
        if (neutral && n < seen * COLOURED) return Neutral
        if (n == 0) return if (neutral) Neutral else null
        return Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }
}

/** HTTP client for small UI downloads (cover colours). */
object SharedHttp {
    val client: okhttp3.OkHttpClient by lazy {
        okhttp3.OkHttpClient.Builder().callTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build()
    }
}
