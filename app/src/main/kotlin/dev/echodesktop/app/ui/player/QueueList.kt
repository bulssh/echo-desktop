package dev.echodesktop.app.ui.player

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount
import dev.echodesktop.app.ui.components.ItemAction
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.TrackRow
import dev.echodesktop.core.playback.PlayerController
import kotlin.math.roundToInt

/** The queue: click to play, drag the handle to reorder; the menu of a row removes it. */
@Composable
internal fun QueueList(player: PlayerController) {
    val state by player.state.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(state.index) { if (state.index >= 0) runCatching { listState.animateScrollToItem(state.index) } }
    Column {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Up next"), style = MaterialTheme.typography.titleLarge)
            Text(
                trCount(state.items.size, "{} track", "{} tracks"), Modifier.weight(1f).padding(start = 12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.items.isNotEmpty()) TextButton(onClick = { player.clear() }) { Text(tr("Clear")) }
        }
        LazyColumn(state = listState) {
            itemsIndexed(state.items, key = { _, it -> it.uid }) { i, item ->
                // Drag the handle to reorder: the row follows the pointer and lands where it is dropped.
                var offset by remember(item.uid) { mutableStateOf(0f) }
                var rowHeight by remember { mutableStateOf(1) }
                val dragging = offset != 0f
                val handle = @Composable {
                    Icon(
                        LineIcons.Grip, tr("Drag to reorder"),
                        Modifier.pointerHoverIcon(PointerIcon.Hand)
                            .pointerInput(item.uid, state.items.size) {
                                detectDragGestures(
                                    onDragEnd = {
                                        val target = (i + (offset / rowHeight).roundToInt()).coerceIn(0, state.items.lastIndex)
                                        offset = 0f
                                        if (target != i) player.move(i, target)
                                    },
                                    onDragCancel = { offset = 0f },
                                ) { change, amount -> change.consume(); offset += amount.y }
                            }.padding(start = 2.dp, end = 8.dp, top = 12.dp, bottom = 12.dp).size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    Modifier.onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = offset },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // In a box: the row has a menu around it, which a weight of its own would not go through, and the handle had no room left.
                    Box(Modifier.weight(1f)) {
                        TrackRow(
                            item.track, null, i == state.index, onClick = { player.jumpTo(i) },
                            actions = listOf(
                                ItemAction(tr("Remove")) { player.remove(i) },
                                ItemAction(tr("Move up")) { player.move(i, i - 1) },
                                ItemAction(tr("Move down")) { player.move(i, i + 1) },
                            ), showAlbum = false, numbered = false,
                            first = i == 0, last = i == state.items.lastIndex,
                        )
                    }
                    handle()
                }
            }
        }
    }
}
