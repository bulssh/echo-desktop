package dev.echodesktop.app.ui.player

import dev.echodesktop.app.ui.components.LeftToRight
import androidx.compose.foundation.layout.size
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.echodesktop.app.ui.ThemeSettings
import dev.echodesktop.app.ui.colorScheme
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.RepeatMode
import dev.echodesktop.app.ui.components.sliderKeys
import dev.echodesktop.app.ui.components.Tooltip

/** Full-window player: large cover, blurred background, controls, queue and lyrics. */
@Composable
fun NowPlaying(
    player: PlayerController,
    theme: ThemeSettings,
    dynamicColors: Boolean,
    systemDark: Boolean,
    /** Queue, lyrics and details; its close button calls the lambda it is given. */
    sidePanel: @Composable (onClose: () -> Unit) -> Unit,
    onClose: () -> Unit,
    onOpenArtist: () -> Unit,
    showVideo: Boolean = false,
    visualizer: Boolean = false,
    waveLook: dev.echodesktop.app.ui.components.WaveLook = dev.echodesktop.app.ui.components.WaveLook(),
) {
    val state by player.state.collectAsState()
    val item = state.current ?: run { onClose(); return }
    val track = state.loadedTrack ?: item.track
    var accent by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(track.cover) { accent = if (dynamicColors) Palette.dominant(track.cover) else null }
    val scheme = colorScheme(theme.copy(accent = accent ?: theme.accent), systemDark)
    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                dev.echodesktop.app.ui.components.BlurredBackdrop(track.cover, Modifier.fillMaxSize(), alpha = 0.35f)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))))
                BoxWithConstraints(Modifier.fillMaxSize()) {
                // Narrow windows: the queue / lyrics panel opens over the player instead of taking half of it.
                val panelInline = maxWidth >= PANEL_INLINE_WIDTH
                var panelOpen by remember { mutableStateOf(false) }
                val margin = if (maxWidth < 600.dp) 12.dp else 24.dp
                val panelWidth = 380.dp.coerceAtMost(maxWidth)
                Row(Modifier.fillMaxSize()) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(margin)) {
                        // Low windows: the cover shrinks, then gives way, and the upper part scrolls;
                        // the playback controls stay pinned at the bottom, always reachable.
                        val size = min(maxWidth, maxHeight - 340.dp)
                        val showCover = size >= 96.dp
                        val waveWidth = if (showCover) size else maxWidth
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(Modifier.fillMaxWidth()) {
                                IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, tr("Close the player (Esc)")) }
                                val from = if (state.trackMix) "TrackMix" else item.context?.title
                                Box(Modifier.weight(1f).align(Alignment.CenterVertically)) {
                                    from?.let { title ->
                                        Text(tr("Playing from {}", title), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (!panelInline) {
                                    IconButton(onClick = { panelOpen = true }) {
                                        Icon(dev.echodesktop.app.ui.components.LineIcons.Lyrics, tr("Queue, lyrics and details"), Modifier.size(20.dp))
                                    }
                                }
                            }
                            if (showCover) {
                                if (showVideo && state.hasVideo) {
                                    VideoSurface(player, Modifier.size(size))
                                } else {
                                    CoverCarousel(player, track.cover, size)
                                }
                            }
                            Text(track.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            Text(track.artists.joinToString(", ") { it.name }, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clickable(onClick = onOpenArtist))
                            if (visualizer) {
                                val engineState by player.engineState.collectAsState()
                                dev.echodesktop.app.ui.components.Waveform(
                                    player::level, playing = !engineState.isPaused, color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.width(waveWidth).height(44.dp), look = waveLook, cover = track.cover,
                                )
                            }
                        }
                            TransportControls(player, wide = true)
                        }
                    }
                    if (panelInline) Box(Modifier.width(380.dp).fillMaxHeight()) { sidePanel(onClose) }
                }
                if (!panelInline && panelOpen) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(interactionSource = null, indication = null) { panelOpen = false })
                    Box(Modifier.align(Alignment.TopEnd).width(panelWidth).fillMaxHeight().shadow(18.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 1f))) {
                        sidePanel { panelOpen = false }
                    }
                }
                }
            }
        }
    }
}

/** From this width the queue / lyrics panel sits beside the full player. */
private val PANEL_INLINE_WIDTH = 900.dp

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
private fun VideoSurface(player: PlayerController, modifier: Modifier) {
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
private fun CoverCarousel(player: PlayerController, cover: ImageHolder?, size: androidx.compose.ui.unit.Dp) {
    var swipe by remember { mutableFloatStateOf(0f) }
    var zoom by remember(cover) { mutableFloatStateOf(1f) }
    val shown by animateFloatAsState(swipe * 6f)
    Box(
        Modifier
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
        Cover(cover, size, shape = androidx.compose.foundation.shape.RoundedCornerShape(4))
    }
}

/** Seek bar and playback buttons shared by the full player and the mini player. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TransportControls(player: PlayerController, wide: Boolean) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val track = state.loadedTrack ?: state.current?.track
    val duration = if (state.isLive) 0L else engine.durationMs ?: track?.duration ?: 0L
    var seeking by remember { mutableStateOf<Float?>(null) }
    LeftToRight {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Slider(
                value = seeking ?: if (duration > 0) (state.positionMs(engine).toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { seeking = it },
                onValueChangeFinished = { seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null },
                enabled = duration > 0,
                modifier = Modifier.sliderKeys(
                    value = if (duration > 0) (state.positionMs(engine).toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    range = 0f..1f,
                    step = if (duration > 0) 5_000f / duration else 0.05f,
                    onChange = { player.seekTo((it * duration).toLong()) },
                    bigStep = if (duration > 0) 30_000f / duration else 0.25f,
                    enabled = duration > 0, snap = false, ownFocus = false,
                ),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration(state.positionMs(engine)), style = MaterialTheme.typography.labelSmall)
                Box(Modifier.weight(1f))
                Text(if (state.isLive) tr("Live") else formatDuration(duration), style = MaterialTheme.typography.labelSmall)
            }
            // Wraps onto two lines rather than cutting buttons off in narrow windows.
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 2.dp, Alignment.CenterHorizontally),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (wide) TextButton(onClick = { player.setShuffle(!state.shuffle) }) {
                    Text(tr("Shuffle"), color = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Tooltip(tr("Previous")) { IconButton(onClick = { player.previous() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, tr("Previous")) } }
                FilledIconButton(onClick = { player.togglePlay() }) {
                    when {
                        state.isLoading || engine.isBuffering -> dev.echodesktop.app.ui.components.Spinner(tag = "now playing", size = 20.dp, strokeWidth = 2.dp)
                        engine.isPaused -> Icon(Icons.Default.PlayArrow, "Play")
                        else -> Text("❚❚", fontWeight = FontWeight.Bold)
                    }
                }
                Tooltip(tr("Next")) { IconButton(onClick = { player.next() }, enabled = state.canNext) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, tr("Next")) } }
                if (wide) Tooltip(repeatLabel(state.repeat)) {
                    TextButton(onClick = {
                        player.setRepeat(state.repeat.toggled())
                    }) {
                        Icon(Icons.Default.Refresh, repeatLabel(state.repeat), tint = if (state.repeat == RepeatMode.Off) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                        if (state.repeat == RepeatMode.One) Text("1")
                    }
                }
                if (state.liked != null) Tooltip(tr("Like")) {
                    IconButton(onClick = { player.toggleLike() }) {
                        Icon(if (state.liked == true) Icons.Default.Favorite else Icons.Default.FavoriteBorder, tr("Like"))
                    }
                }
            }
        }
    }
}

/** Extracts an accent colour from cover art (average of saturated pixels). */
object Palette {
    private val cache = object : LinkedHashMap<String, Color>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > 64
    }

    suspend fun dominant(image: ImageHolder?): Color? {
        val holder = image as? ImageHolder.NetworkRequestImageHolder ?: return null
        val url = holder.request.url
        synchronized(cache) { cache[url] }?.let { return it }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val request = okhttp3.Request.Builder().url(url).apply { holder.request.headers.forEach { (k, v) -> header(k, v) } }.build()
                val bytes = SharedHttp.client.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) return@runCatching null
                    r.body.source().readByteArray(minOf(r.body.contentLength().takeIf { it > 0 } ?: MAX_IMAGE, MAX_IMAGE))
                }
                val img = javax.imageio.ImageIO.read(bytes.inputStream()) ?: return@runCatching null
                fromPixels(img)
            }.getOrNull()?.also { c -> synchronized(cache) { cache[url] = c } }
        }
    }

    private const val MAX_IMAGE = 8L * 1024 * 1024

    fun fromPixels(img: java.awt.image.BufferedImage): Color? {
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        val stepX = (img.width / 32).coerceAtLeast(1)
        val stepY = (img.height / 32).coerceAtLeast(1)
        for (y in 0 until img.height step stepY) for (x in 0 until img.width step stepX) {
            val rgb = img.getRGB(x, y)
            val pr = rgb shr 16 and 0xFF; val pg = rgb shr 8 and 0xFF; val pb = rgb and 0xFF
            val max = maxOf(pr, pg, pb); val min = minOf(pr, pg, pb)
            if (max < 40 || max - min < 30) continue // skip dark and grey pixels
            r += pr; g += pg; b += pb; n++
        }
        if (n == 0) return null
        return Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }
}

/** HTTP client for small UI downloads (cover colours). */
object SharedHttp {
    val client: okhttp3.OkHttpClient by lazy {
        okhttp3.OkHttpClient.Builder().callTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build()
    }
}
