package dev.echodesktop.app.ui.components

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import dev.echodesktop.core.util.BoxBlur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A blurred copy of a text, in white, [pad] px larger on every side than the content. */
private class BlurredCopy(val radiusPx: Float, val pad: Int, val image: ImageBitmap)

/**
 * Same look as `Modifier.blur(radius, Unbounded)` for a text drawn in [ink] (lyrics), but the blur is
 * computed once and kept as a bitmap: a live blur is recomputed on every frame of the window,
 * which doubled Echo's CPU use while the lyrics panel was open during playback. While [radius]
 * changes (animation) the live blur is used; [key] identifies the content (its text).
 */
@Composable
fun Modifier.cachedTextBlur(radius: Dp, key: Any, ink: Color, alpha: () -> Float = { 1f }): Modifier {
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    if (radiusPx < 0.5f) return this
    if (!PerfFlags.blurCache) return graphicsLayer { this.alpha = alpha() }.blur(radius, BlurredEdgeTreatment.Unbounded)
    val sigma = radiusPx * 0.57735f + 0.5f // Skia's radius-to-sigma conversion used by Modifier.blur
    // Three box passes of this radius approximate a Gaussian of that sigma.
    val boxRadius = ((sqrt(4 * sigma * sigma + 1) - 1) / 2).roundToInt().coerceAtLeast(1)
    val pad = ceil(boxRadius * 3f).toInt() + 2
    var copy by remember(key) { mutableStateOf<BlurredCopy?>(null) }
    val ready = copy?.takeIf { abs(it.radiusPx - radiusPx) < 0.5f }
    if (ready != null) {
        val tint = remember(ink) { ColorFilter.tint(ink) }
        return drawWithContent { drawImage(ready.image, topLeft = Offset(-ready.pad.toFloat(), -ready.pad.toFloat()), alpha = alpha(), colorFilter = tint) }
    }
    val layer = rememberGraphicsLayer()
    LaunchedEffect(key, radiusPx) {
        delay(SETTLE_MS) // wait for the radius animation to finish
        // Not drawn yet (or zero-sized): nothing to capture, the live blur stays.
        if (layer.size.width <= 2 * pad || layer.size.height <= 2 * pad) return@LaunchedEffect
        val captured = runCatching { layer.toImageBitmap() }.getOrNull() ?: return@LaunchedEffect
        if (captured.width <= 2 * pad || captured.height <= 2 * pad) return@LaunchedEffect
        val image = withContext(Dispatchers.Default) {
            val awt = captured.toAwtImage()
            val w = awt.width
            val h = awt.height
            val pixels = awt.getRGB(0, 0, w, h, null, 0, w)
            // White everywhere, only the alpha differs: blurring all channels then blurs the alpha
            // alone, with no dark fringe from transparent (black) pixels.
            for (i in pixels.indices) pixels[i] = pixels[i] or 0x00FFFFFF
            val out = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            out.setRGB(0, 0, w, h, BoxBlur.blur(pixels, w, h, boxRadius), 0, w)
            out.toComposeImageBitmap()
        }
        copy = BlurredCopy(radiusPx, pad, image)
    }
    // The fade is applied outside the recording so that the capture stays opaque.
    return graphicsLayer { this.alpha = alpha() }.blur(radius, BlurredEdgeTreatment.Unbounded).drawWithContent {
        // Records the sharp content with room for the blur to spread, then draws it (blurred live).
        layer.record(size = IntSize(size.width.toInt() + 2 * pad, size.height.toInt() + 2 * pad)) {
            translate(pad.toFloat(), pad.toFloat()) { this@drawWithContent.drawContent() }
        }
        translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(layer) }
    }
}

private const val SETTLE_MS = 600L
