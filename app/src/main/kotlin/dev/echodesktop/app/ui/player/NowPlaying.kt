package dev.echodesktop.app.ui.player

import dev.echodesktop.app.platform.DecodedPicture
import dev.echodesktop.app.ui.Corners
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.echodesktop.app.ui.colorScheme
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.CoverPictures
import dev.echodesktop.core.playback.PlayerController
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
    ExpressiveNowPlaying(player, lyrics, fullScreen, onFullScreen, onClose, onOpenArtist, showVideo, shapedCover)
}

/** Colours of the dark theme over a [PlayerBackdrop], whatever the theme of the application: it is always dark enough for them. */
@Composable
internal fun OverCover(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
}

/** The cover, very blurred, under a veil light enough to keep its colours. */
@Composable
internal fun PlayerBackdrop() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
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
        picture()
    }
}

/** Position and playback buttons of the full player and of the full-screen lyrics, white on their background. */
@Composable
internal fun PlayerControls(player: PlayerController) {
    ExpressiveControls(player)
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

    /** Null when the cover cannot be read. */
    suspend fun dominant(image: ImageHolder?): Color? {
        val key = CoverPictures.key(image) ?: return null
        synchronized(cache) { cache[key] }?.let { return it }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { CoverPictures.read(image)?.let { fromPixels(it, neutral = true) } }
                .getOrNull()?.also { c -> synchronized(cache) { cache[key] = c } }
        }
    }

    /** With [neutral], a cover without colour gives [Neutral] instead of null. */
    fun fromPixels(img: DecodedPicture, neutral: Boolean = false): Color? {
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
