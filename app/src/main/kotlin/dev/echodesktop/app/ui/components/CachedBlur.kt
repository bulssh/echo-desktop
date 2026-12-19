package dev.echodesktop.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import dev.echodesktop.core.util.BoxBlur
import dev.echodesktop.core.util.WhiteBlur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Same look as `Modifier.blur(radius, Unbounded)` for white content (lyrics), drawn from bitmaps
 * blurred once on the CPU: a live blur is recomputed on every frame of the window.
 *
 * The sharp content is read back from the GPU once per line ([key] + size), then each whole box
 * radius is blurred once and kept in [WhiteBlurCache]. Any radius, during the blur animation
 * too, is drawn as the mix of the two nearest whole radii (which matches a Gaussian closer than
 * rounding). Until those bitmaps exist the live blur is used, so nothing ever looks different.
 */
@Composable
fun Modifier.cachedWhiteBlur(radius: Dp, key: Any): Modifier {
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    if (radiusPx < 0.5f) return this
    if (!PerfFlags.blurCache) return blur(radius, BlurredEdgeTreatment.Unbounded)
    var nodeSize by remember { mutableStateOf(IntSize.Zero) }
    var filled by remember { mutableIntStateOf(0) } // bumped when bitmaps for this line arrive
    val id = WhiteBlurCache.Id(key, nodeSize)
    val mix = WhiteBlur.mix(WhiteBlur.boxRadius(radiusPx))
    val low = remember(id, mix.low, filled) { WhiteBlurCache.blurred(id, mix.low) }
    val high = remember(id, mix.high, filled) { WhiteBlurCache.blurred(id, mix.high) }
    val tracked = onSizeChanged { nodeSize = it }
    if (low != null && (high != null || mix.highWeight <= MIN_WEIGHT)) {
        val w = mix.highWeight
        return tracked.drawWithContent {
            if (w <= MIN_WEIGHT || high == null) {
                drawBlurred(low, 1f, BlendMode.SrcOver)
            } else {
                // Cross-fade: low·(1-w) + high·w, exact in premultiplied alpha with Plus.
                drawBlurred(low, 1f - w, BlendMode.SrcOver)
                drawBlurred(high, w, BlendMode.Plus)
            }
        }
    }
    LaunchedEffect(id, mix.low, mix.high) {
        if (nodeSize == IntSize.Zero) return@LaunchedEffect
        if (WhiteBlurCache.ensure(id, mix.low, mix.high)) filled++
    }
    val layer = rememberGraphicsLayer()
    val livePad = WhiteBlur.padFor(mix.high)
    LaunchedEffect(id) {
        if (nodeSize == IntSize.Zero || WhiteBlurCache.hasSharp(id)) return@LaunchedEffect
        delay(CAPTURE_DELAY_MS) // let the line be drawn into the layer first
        val pad = layer.size.width.let { (it - nodeSize.width) / 2 }
        if (pad < 0 || layer.size.width <= 0 || layer.size.height <= 0) return@LaunchedEffect
        if (layer.size.width != nodeSize.width + 2 * pad || layer.size.height != nodeSize.height + 2 * pad) return@LaunchedEffect
        val captured = runCatching { layer.toImageBitmap() }.getOrNull() ?: return@LaunchedEffect
        if (captured.width != layer.size.width || captured.height != layer.size.height) return@LaunchedEffect
        val ok = withContext(Dispatchers.Default) {
            val awt = captured.toAwtImage()
            WhiteBlurCache.putSharp(id, awt.width, awt.height, pad, awt.getRGB(0, 0, awt.width, awt.height, null, 0, awt.width))
            WhiteBlurCache.ensure(id, mix.low, mix.high)
        }
        if (ok) filled++
    }
    return tracked.blur(radius, BlurredEdgeTreatment.Unbounded).drawWithContent {
        // Records the sharp content with room for the blur to spread, then draws it (blurred live).
        layer.record(size = IntSize(size.width.toInt() + 2 * livePad, size.height.toInt() + 2 * livePad)) {
            translate(livePad.toFloat(), livePad.toFloat()) { this@drawWithContent.drawContent() }
        }
        translate(-livePad.toFloat(), -livePad.toFloat()) { drawLayer(layer) }
    }
}

private fun DrawScope.drawBlurred(b: WhiteBlurCache.Blurred, alpha: Float, mode: BlendMode) =
    drawImage(b.image, topLeft = Offset(-b.pad.toFloat(), -b.pad.toFloat()), alpha = alpha, blendMode = mode)

private const val CAPTURE_DELAY_MS = 120L

/** Below this weight the larger radius is not drawn. */
private const val MIN_WEIGHT = 0.004f

/**
 * Sharp captures and blurred bitmaps of lyric lines, shared by every line on screen and kept
 * when lines scroll away (most come back blurred differently a few seconds later).
 * Bounded in bytes so a long session never grows it.
 */
object WhiteBlurCache {
    data class Id(val key: Any, val size: IntSize)
    class Blurred(val pad: Int, val image: ImageBitmap)
    private class Sharp(val width: Int, val height: Int, val pad: Int, val pixels: IntArray)

    private const val MAX_SHARP_BYTES = 24L shl 20
    private const val MAX_BLURRED_BYTES = 64L shl 20

    private val sharp = Lru<Id, Sharp>(MAX_SHARP_BYTES) { it.pixels.size * 4L }
    private val blurred = Lru<Pair<Id, Int>, Blurred>(MAX_BLURRED_BYTES) { it.image.width * it.image.height * 4L }

    fun hasSharp(id: Id): Boolean = sharp.get(id) != null
    fun blurred(id: Id, box: Int): Blurred? = blurred.get(id to box)

    fun putSharp(id: Id, width: Int, height: Int, pad: Int, pixels: IntArray) {
        sharp.put(id, Sharp(width, height, pad, WhiteBlur.whiten(pixels)))
    }

    /** Blurs the missing radii from the sharp capture; false when there is no capture yet. */
    suspend fun ensure(id: Id, vararg boxes: Int): Boolean = withContext(Dispatchers.Default) {
        val src = sharp.get(id) ?: return@withContext false
        for (box in boxes) {
            if (blurred.get(id to box) != null) continue
            val pad = WhiteBlur.padFor(box)
            val pixels = WhiteBlur.repad(src.pixels, src.width, src.height, src.pad, pad)
            val w = src.width - 2 * src.pad + 2 * pad
            val h = src.height - 2 * src.pad + 2 * pad
            val out = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            out.setRGB(0, 0, w, h, BoxBlur.blur(pixels, w, h, box), 0, w)
            blurred.put(id to box, Blurred(pad, out.toComposeImageBitmap()))
        }
        true
    }

    private class Lru<K : Any, V : Any>(private val maxBytes: Long, private val weight: (V) -> Long) {
        private val map = LinkedHashMap<K, V>(64, 0.75f, true)
        private var bytes = 0L

        @Synchronized fun get(key: K): V? = map[key]

        @Synchronized fun put(key: K, value: V) {
            map.put(key, value)?.let { bytes -= weight(it) }
            bytes += weight(value)
            val it = map.entries.iterator()
            while (bytes > maxBytes && map.size > 1 && it.hasNext()) {
                val e = it.next()
                if (e.key == key) continue
                bytes -= weight(e.value)
                it.remove()
            }
        }
    }
}
