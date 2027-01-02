package dev.echodesktop.app.ui.components

import dev.echodesktop.app.platform.IS_DESKTOP
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.m3.MorphIconButton
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.Springs

// Covers of the Material 3 look: the shape tells what the picture stands for.

/** Clover for a playlist, cookie for a radio or a mix, its own shape for an artist, [square] for the rest. */
internal fun kindShape(item: EchoMediaItem, square: Shape = Corners.Card): Shape = when (item) {
    is Playlist -> Shapes3.Clover4
    is Radio -> Shapes3.Cookie9
    is Artist -> artistShape(item)
    else -> square
}

/** In a row, each [place] has its own shape: tracks take one of these, albums one of [ALBUM_CORNERS]. */
private val trackShapes by lazy { listOf(Shapes3.Sunny, Shapes3.Cookie4, Shapes3.Cookie6, Shapes3.SoftBurst, Shapes3.Cookie7) }

/** Corners in percent of the side, from the top start one, clockwise. */
private val ALBUM_CORNERS = listOf(
    listOf(31, 50, 31, 50), listOf(50, 50, 50, 50), listOf(50, 16, 50, 16), listOf(16, 50, 50, 50),
    listOf(16, 50, 16, 50), listOf(50, 50, 16, 50), listOf(31, 31, 31, 31),
)
private const val SQUARE_CORNER = 16f

/** Shape of an album in a row, [open] of the way to the plain rounded square that shows more of the picture. */
private fun albumShape(place: Int, open: Float): Shape {
    val (a, b, c, d) = ALBUM_CORNERS[place % ALBUM_CORNERS.size].map { CornerSize((it + (SQUARE_CORNER - it) * open).roundToInt().coerceIn(0, 50)) }
    return RoundedCornerShape(a, b, c, d)
}

@Composable
private fun shapeInRow(item: EchoMediaItem, place: Int, hovered: Boolean): Shape {
    val open by animateFloatAsState(if (hovered && item is Album) 1f else 0f, Springs.slow())
    return when (item) {
        is Album -> remember(place, open) { albumShape(place, open) }
        is Track -> trackShapes[place % trackShapes.size]
        else -> remember(item) { kindShape(item) }
    }
}

/** Card of a row or a grid: shaped cover, then its name in the middle. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShapedCard(item: EchoMediaItem, onClick: () -> Unit, actions: List<ItemAction>, width: Dp, place: Int?, extensionId: String?, onPlay: (() -> Unit)?) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val shape = if (place == null) remember(item) { kindShape(item) } else shapeInRow(item, place, hovered)
    val zoom by animateFloatAsState(if (hovered) 1.06f else 1f, Springs.slow())
    ContextMenuArea(items = { actions.menuItems() }) {
        Column(
            Modifier.width(width).hoverable(interaction)
                .combinedClickable(interaction, null, onClick = onClick, onLongClick = if (IS_DESKTOP) ({ actions.firstOrNull()?.run?.invoke() }) else null),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                // The picture grows inside its shape.
                Box(Modifier.size(width).clip(shape).indication(interaction, ripple())) {
                    Cover(PlaylistCovers.coverOf(extensionId, item), width, Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom }, shape = androidx.compose.ui.graphics.RectangleShape, name = (item as? Track)?.stationName)
                }
                if (hovered && onPlay != null) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                    MorphIconButton(LineIcons.Play, tr("Play"), 48.dp, square = true, container = colors.primary, content = colors.onPrimary, onClick = onPlay)
                }
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                // Only what is on this computer is marked: the rest is online.
                if (item !is Artist && LocalAvailability.current.isLocal(item)) Icon(Signs.Offline, tr("Local"), Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
            item.subtitleWithE?.let {
                Text(it, Modifier.fillMaxWidth().padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
