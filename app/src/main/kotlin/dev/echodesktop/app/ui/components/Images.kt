package dev.echodesktop.app.ui.components

import dev.echodesktop.app.ui.Corners
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import dev.brahmkshatriya.echo.common.models.ImageHolder

/** Cover art for any [ImageHolder]; falls back to a neutral placeholder. */
@Composable
fun Cover(
    image: ImageHolder?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = Corners.Item,
    circle: Boolean = false,
    /** The whole picture, with room left around it if it is not square, instead of one that fills the shape. */
    whole: Boolean = false,
) {
    val scale = if (whole) ContentScale.Fit else ContentScale.Crop
    val clipShape = if (circle) Corners.Pill else shape
    val base = modifier.size(size).clip(clipShape).background(MaterialTheme.colorScheme.surfaceVariant)
    when (image) {
        is ImageHolder.NetworkRequestImageHolder -> {
            val context = LocalPlatformContext.current
            // Built once per image: a fresh request on every recomposition made rows re-resolve while scrolling.
            val request = remember(image, context) { image.toRequest(context).build() }
            AsyncImage(model = request, contentDescription = null, modifier = base, contentScale = scale, filterQuality = FilterQuality.High)
        }
        is ImageHolder.ResourceUriImageHolder ->
            AsyncImage(model = image.uri, contentDescription = null, modifier = base, contentScale = scale, filterQuality = FilterQuality.High)
        is ImageHolder.HexColorImageHolder -> Box(base.background(parseHex(image.hex)))
        else -> Box(base, contentAlignment = Alignment.Center) {
            Icon(
                if (circle) Icons.Default.Person else Icons.Default.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
        }
    }
}

internal fun ImageHolder.NetworkRequestImageHolder.toRequest(context: PlatformContext): ImageRequest.Builder =
    ImageRequest.Builder(context).data(request.url).apply {
        if (request.headers.isNotEmpty()) httpHeaders(NetworkHeaders.Builder().apply { request.headers.forEach { (k, v) -> set(k, v) } }.build())
    }

fun parseHex(hex: String): Color = runCatching {
    val v = hex.removePrefix("#").toLong(16)
    if (hex.length > 7) Color(v.toInt()) else Color((0xFF000000 or v).toInt())
}.getOrDefault(Color.Gray)
