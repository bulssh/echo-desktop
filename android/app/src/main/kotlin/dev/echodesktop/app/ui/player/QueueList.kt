package dev.echodesktop.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount
import dev.echodesktop.app.ui.components.BottomSheet
import dev.echodesktop.app.ui.components.IconMenuItem
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.SheetEntry
import dev.echodesktop.app.ui.components.TrackRow
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.QueueItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The queue of a phone. A long press lifts a song and shows three bars on the left of each one: a finger on them moves
 * the song. The dots on the right open its menu, with [entries] after "Remove". "Done" or the way back ends it.
 */
@Composable
internal fun QueueList(player: PlayerController, entries: (QueueItem) -> List<IconMenuItem> = { emptyList() }) {
    val state by player.state.collectAsState()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var sorting by remember { mutableStateOf(false) }
    var menuOf by remember { mutableStateOf<QueueItem?>(null) }
    val drag = remember(list) { QueueDrag(list, scope) }
    val current = state.current?.uid
    LaunchedEffect(current) { if (state.index >= 0 && !sorting) runCatching { list.animateScrollToItem(state.index) } }
    // The player has the new order: the one that was drawn meanwhile is no longer needed.
    LaunchedEffect(state.items) { drag.forget() }
    LaunchedEffect(drag.uid) { if (drag.uid != null) drag.scrollAtTheEdges() }
    BackHandler(sorting) { sorting = false }
    Column {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Up next"), style = MaterialTheme.typography.titleLarge)
            Text(trCount(state.items.size, "{} track", "{} tracks"), Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { if (sorting) sorting = false else player.clear() }) { Text(tr(if (sorting) "Done" else "Clear")) }
        }
        val shown = drag.order ?: state.items
        LazyColumn(state = list) {
            itemsIndexed(shown, key = { _, it -> it.uid }) { i, item ->
                val lifted = drag.uid == item.uid
                val pinnable = LocalPinnableContainer.current
                val grab = { drag.start(item.uid, state.items, pinnable?.pin()) }
                val drop = { drag.drop({ player.state.value.items }) { from, to -> player.move(from, to) } }
                val (before, after, remove) = Triple(tr("Move up"), tr("Move down"), tr("Remove"))
                // On the row itself: the list only reads its place and its height above the others there.
                Box(
                    Modifier
                        // The others make room; the one under the finger only follows it.
                        .animateItem(fadeInSpec = null, placementSpec = if (lifted) null else spring(0.8f, 380f, IntOffset.VisibilityThreshold), fadeOutSpec = null)
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (lifted) drag.shift() else 0f
                            val size = if (lifted) 1.03f else 1f
                            scaleX = size; scaleY = size
                        }
                        .grabbed(item.uid, held = true, onGrab = {
                            // Not twice: the bars of this row may already hold it.
                            (drag.uid == null).also { if (it) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); sorting = true; grab() } }
                        }, onMove = drag::moveBy, onDrop = drop)
                        // For a screen reader, without a finger to drag.
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(before) { player.move(i, i - 1); true }, CustomAccessibilityAction(after) { player.move(i, i + 1); true },
                                CustomAccessibilityAction(remove) { player.remove(i); true },
                            )
                        },
                ) {
                    TrackRow(
                        item.track, null, item.uid == current, onClick = { player.jumpTo(state.items.indexOfFirst { it.uid == item.uid }) }, actions = emptyList(),
                        showAlbum = false, numbered = false, first = i == 0, last = i == shown.lastIndex,
                        leading = {
                            androidx.compose.animation.AnimatedVisibility(sorting) {
                                // The whole height of the row and more than the bars: easy to take with a thumb.
                                Box(Modifier.grabbed(item.uid, held = false, onGrab = { grab(); true }, onMove = drag::moveBy, onDrop = drop).size(width = 44.dp, height = 48.dp), contentAlignment = Alignment.CenterStart) {
                                    Icon(LineIcons.Menu, tr("Drag to reorder"), Modifier.padding(start = 4.dp).size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        },
                        trailing = if (!sorting) null else ({ RoundButton(LineIcons.More, tr("More"), size = 44.dp, iconSize = 22.dp) { menuOf = item } }),
                    )
                }
            }
        }
    }
    menuOf?.let { item ->
        BottomSheet({ menuOf = null }) {
            SheetEntry(IconMenuItem(tr("Remove"), LineIcons.Trash) { menuOf = null; player.remove(state.items.indexOfFirst { it.uid == item.uid }) })
            entries(item).forEach { action -> SheetEntry(action) { menuOf = null; action.onClick() } }
        }
    }
}

/** A song being moved in the list: where it is drawn, and the order of the others around it. */
private class QueueDrag(private val list: LazyListState, private val scope: CoroutineScope) {
    var uid by mutableStateOf<String?>(null)
        private set

    /** The order to draw, until the player has it. */
    var order by mutableStateOf<List<QueueItem>?>(null)
        private set

    /** Top of the song that is moved, from the top of the list. */
    private var top by mutableFloatStateOf(0f)
    private var grabbedAt = 0f
    private var release: (() -> Unit)? = null
    private var landing: Job? = null

    private fun row(key: Any?) = list.layoutInfo.visibleItemsInfo.find { it.key == key }

    fun shift() = row(uid)?.let { top - it.offset } ?: 0f

    /** [pin] keeps the row alive when the list scrolls away from its place. */
    fun start(item: String, items: List<QueueItem>, pin: PinnableContainer.PinnedHandle?) {
        end()
        val row = row(item) ?: return pin?.release() ?: Unit
        top = row.offset.toFloat()
        grabbedAt = top
        order = items
        uid = item
        release = { pin?.release() }
    }

    fun moveBy(amount: Float) {
        if (uid == null || landing != null) return
        top += amount
        makeRoom()
    }

    /** Puts the song in the place of the one that its middle has reached. */
    private fun makeRoom() {
        val now = order ?: return
        val size = row(uid)?.size ?: return
        val middle = top + size / 2
        val over = list.layoutInfo.visibleItemsInfo.find { it.key != uid && middle >= it.offset && middle < it.offset + it.size } ?: return
        val from = now.indexOfFirst { it.uid == uid }
        val to = now.indexOfFirst { it.uid == over.key }
        if (from < 0 || to < 0) return
        // The list follows its first row by default: it must stay where it is.
        if (from == list.firstVisibleItemIndex || to == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        order = now.toMutableList().apply { add(to, removeAt(from)) }
    }

    suspend fun scrollAtTheEdges() {
        var before = withFrameNanos { it }
        while (uid != null) {
            val seconds = withFrameNanos { now -> ((now - before) / 1e9f).also { before = now } }
            val size = row(uid)?.size ?: continue
            if (landing != null) continue
            val info = list.layoutInfo
            val speed = edgeSpeed(top, size, info.viewportStartOffset, info.viewportEndOffset, grabbedAt)
            if (speed != 0f && list.scrollBy(speed * seconds.coerceAtMost(0.05f)) != 0f) makeRoom()
        }
    }

    /** The song goes to its place, then [move] is told what to change in the queue, which may no longer be the one of the start. */
    fun drop(items: () -> List<QueueItem>, move: (Int, Int) -> Unit) {
        val moved = uid ?: return
        if (landing != null) return
        landing = scope.launch {
            row(moved)?.let { place -> animate(top, place.offset.toFloat(), animationSpec = Springs.fast()) { value, _ -> top = value } }
            val change = order?.let { changeOf(items().map(QueueItem::uid), it.map(QueueItem::uid), moved) }
            uid = null
            finish()
            if (change == null) order = null else move(change.first, change.second)
        }
    }

    fun forget() { if (uid == null) order = null }

    private fun finish() { release?.invoke(); release = null; landing = null }

    private fun end() { landing?.cancel(); uid = null; finish() }
}

/**
 * How fast the list goes, in pixels per second, when a row of [size] at [top] is pushed against an edge: the further, the
 * faster, up to six rows per second. A row that was [grabbedAt] an edge does nothing until it is moved towards it.
 */
internal fun edgeSpeed(top: Float, size: Int, start: Int, end: Int, grabbedAt: Float): Float {
    if (size <= 0) return 0f
    val near = size / 4f
    val above = start + near - top
    val below = top + size - (end - near)
    val depth = when {
        above > 0 && grabbedAt - top > near -> -above
        below > 0 && top - grabbedAt > near -> below
        else -> return 0f
    }
    return depth.coerceIn(-size.toFloat(), size.toFloat()) * FASTEST_ROWS
}

private const val FASTEST_ROWS = 6

/** What moves [moved] in [items] behind the one it follows in [wanted]: from and to, or null when it stays there. */
internal fun changeOf(items: List<String>, wanted: List<String>, moved: String): Pair<Int, Int>? {
    val from = items.indexOf(moved)
    if (from < 0) return null
    val before = wanted.take(wanted.indexOf(moved).coerceAtLeast(0)).lastOrNull { it in items }
    val behind = if (before == null) -1 else items.indexOf(before)
    val to = if (behind < from) behind + 1 else behind
    return if (to == from) null else from to to
}

/** A finger on this moves something: at once, or after a long press when [held]. The touch, the list and the player under it no longer see it. */
@Composable
private fun Modifier.grabbed(key: Any, held: Boolean, /** False: not now. */ onGrab: () -> Boolean, onMove: (Float) -> Unit, onDrop: () -> Unit): Modifier {
    val grab by rememberUpdatedState(onGrab)
    val move by rememberUpdatedState(onMove)
    val drop by rememberUpdatedState(onDrop)
    return pointerInput(key, held) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = if (held) PointerEventPass.Final else PointerEventPass.Initial)
            if (held) {
                val waited = try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed || (change.previousPressed && change.isConsumed) || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                        }
                        false
                    }
                } catch (_: PointerEventTimeoutCancellationException) {
                    true
                }
                if (!waited) return@awaitEachGesture
            } else down.consume()
            if (!grab()) return@awaitEachGesture
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change != null) move(change.position.y - change.previousPosition.y)
                    event.changes.forEach { it.consume() }
                    if (change == null || !change.pressed) break
                }
            } finally {
                drop()
            }
        }
    }
}
