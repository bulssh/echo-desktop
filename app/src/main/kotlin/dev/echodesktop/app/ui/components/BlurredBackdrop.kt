package dev.echodesktop.app.ui.components

import dev.echodesktop.app.platform.toImageBitmap
import dev.echodesktop.app.platform.decodePicture
import dev.echodesktop.app.platform.blurredSquare
import dev.echodesktop.app.platform.DecodedPicture
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.echodesktop.app.ui.player.SharedHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Very blurred cover drawn as a background. The blur is computed once per cover on a 64 px copy
 * and the result is stretched: drawing it costs one bitmap per frame, where a live blur filter
 * over the whole window was recomputed on every repaint (scroll jank, battery drain).
 */
@Composable
fun BlurredBackdrop(image: ImageHolder?, modifier: Modifier = Modifier, alpha: Float = 1f, saturation: Float = 1f) {
    var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(image) { bitmap = BlurredCovers.get(image) }
    val filter = remember(saturation) {
        if (saturation == 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) })
    }
    bitmap?.let {
        Image(it, null, modifier, contentScale = ContentScale.Crop, alpha = alpha, colorFilter = filter, filterQuality = FilterQuality.Medium)
    }
}

/** The picture of a cover, from the network or from this computer, for the background and the colours made from it. */
internal object CoverPictures {
    private const val MAX_IMAGE = 8L * 1024 * 1024

    /** What identifies the picture; null for a cover that cannot be read here. */
    fun key(image: ImageHolder?): String? = when (image) {
        is ImageHolder.ResourceUriImageHolder -> image.uri
        is ImageHolder.NetworkRequestImageHolder -> image.request.url
        else -> null
    }

    /** Blocking; null when there is no such picture or when it cannot be decoded. */
    fun read(image: ImageHolder?): DecodedPicture? = when (image) {
        is ImageHolder.ResourceUriImageHolder -> local(image.uri)
        is ImageHolder.NetworkRequestImageHolder -> download(image)
        else -> null
    }

    private fun download(holder: ImageHolder.NetworkRequestImageHolder): DecodedPicture? {
        val request = okhttp3.Request.Builder().url(holder.request.url).apply { holder.request.headers.forEach { (k, v) -> header(k, v) } }.build()
        val bytes = SharedHttp.client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) return null
            r.body.source().readByteArray(minOf(r.body.contentLength().takeIf { it > 0 } ?: MAX_IMAGE, MAX_IMAGE))
        }
        return decodePicture(bytes)
    }

    /** Local files (downloads, local library): file: URIs only. */
    private fun local(uri: String): DecodedPicture? {
        val file = java.io.File(java.net.URI(uri))
        dev.echodesktop.app.builtin.LocalCovers.ensure(file)
        return if (file.isFile && file.length() <= MAX_IMAGE) decodePicture(file) else null
    }
}

object BlurredCovers {
    private const val SIZE = 64
    private const val RADIUS = 5
    private val cache = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 16
    }

    /** Average luminance of a cover, 0 (black) to 1 (white); null without a cover. */
    suspend fun luminance(image: ImageHolder?): Float? {
        val blurred = get(image) ?: return null
        return withContext(Dispatchers.Default) {
            val pixels = blurred.toPixelMap()
            var sum = 0f
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) sum += pixels[x, y].luminance()
            sum / (pixels.width * pixels.height)
        }
    }

    suspend fun get(image: ImageHolder?): ImageBitmap? {
        val key = CoverPictures.key(image) ?: return null
        synchronized(cache) { cache[key] }?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { CoverPictures.read(image)?.let { blurred(it).toImageBitmap() } }
                .getOrNull()?.also { b -> synchronized(cache) { cache[key] = b } }
        }
    }

    /** Centre square of [source] shrunk to 64 px, then box-blurred. */
    fun blurred(source: DecodedPicture): DecodedPicture = blurredSquare(source, SIZE, RADIUS)
}
