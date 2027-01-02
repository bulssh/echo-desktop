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
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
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
    /** Its initials are written when there is no picture, or when it cannot be loaded. */
    name: String? = null,
) {
    val scale = if (whole) ContentScale.Fit else ContentScale.Crop
    val clipShape = if (circle) Corners.Pill else shape
    val base = modifier.size(size).clip(clipShape).background(MaterialTheme.colorScheme.surfaceVariant)
    when (image) {
        is ImageHolder.NetworkRequestImageHolder -> {
            val context = LocalPlatformContext.current
            // Built once per image: a fresh request on every recomposition made rows re-resolve while scrolling.
            val request = remember(image, context) { image.toRequest(context).build() }
            var failed by remember(request) { mutableStateOf(false) }
            if (failed) NoPicture(name, circle, size, base)
            else AsyncImage(model = request, contentDescription = null, modifier = base, onError = { failed = true }, contentScale = scale, filterQuality = FilterQuality.High)
        }
        is ImageHolder.ResourceUriImageHolder -> {
            var failed by remember(image.uri) { mutableStateOf(false) }
            if (failed) NoPicture(name, circle, size, base)
            else AsyncImage(model = image.uri, contentDescription = null, modifier = base, onError = { failed = true }, contentScale = scale, filterQuality = FilterQuality.High)
        }
        is ImageHolder.HexColorImageHolder -> Box(base.background(parseHex(image.hex)))
        else -> NoPicture(name, circle, size, base)
    }
}

@Composable
private fun NoPicture(name: String?, circle: Boolean, size: Dp, modifier: Modifier) {
    if (name != null) return Initials(name, size, modifier)
    Box(modifier, contentAlignment = Alignment.Center) {
        Icon(if (circle) Icons.Default.Person else Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
    }
}

/** In place of a logo that cannot be found. */
@Composable
private fun Initials(name: String, size: Dp, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val text = remember(name) { initials(name) }
    // Drawn as a picture is: the size of the texts chosen in the system does not change it.
    val height = with(LocalDensity.current) { (size * if (text.length > 2) 0.26f else 0.34f).toSp() }
    Box(modifier.background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
        Text(text, color = colors.onSecondaryContainer, fontSize = height, lineHeight = height, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** "France Inter": FI. "FIP": FIP. "Harbour": H. */
internal fun initials(name: String): String {
    val words = name.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    val first = words.firstOrNull() ?: return "♪"
    if (words.size == 1 && first.length <= 4 && first == first.uppercase()) return first
    return words.take(2).joinToString("") { word -> word.substring(0, word.offsetByCodePoints(0, 1)).uppercase() }
}

internal fun ImageHolder.NetworkRequestImageHolder.toRequest(context: PlatformContext): ImageRequest.Builder =
    ImageRequest.Builder(context).data(request.url).apply {
        if (request.headers.isNotEmpty()) httpHeaders(NetworkHeaders.Builder().apply { request.headers.forEach { (k, v) -> set(k, v) } }.build())
    }

fun parseHex(hex: String): Color = runCatching {
    val v = hex.removePrefix("#").toLong(16)
    if (hex.length > 7) Color(v.toInt()) else Color((0xFF000000 or v).toInt())
}.getOrDefault(Color.Gray)
