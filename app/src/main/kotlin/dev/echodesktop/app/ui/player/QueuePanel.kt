package dev.echodesktop.app.ui.player

import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.ItemAction
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.TrackRow
import dev.echodesktop.core.playback.PlayerController

enum class SidePanelTab { Queue, Lyrics, Info }

@Composable
fun QueuePanel(player: PlayerController, lyrics: @Composable () -> Unit, onClose: () -> Unit) {
    var tab by remember { mutableStateOf(SidePanelTab.Queue) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SidePanelTab.entries.forEach { t -> FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(tr(t.name)) }) }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
                }
            }
            when (tab) {
                SidePanelTab.Queue -> QueueList(player)
                SidePanelTab.Lyrics -> lyrics()
                SidePanelTab.Info -> TrackDetails(player)
            }
        }
    }
}

/** The queue: click to play, drag the handle to reorder. [glass]: over the coloured background of the full player. */
@Composable
internal fun QueueList(player: PlayerController, glass: Boolean = false) {
    val state by player.state.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(state.index) { if (state.index >= 0) runCatching { listState.animateScrollToItem(state.index) } }
    Column {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (glass) Text(tr("Up next"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                trCount(state.items.size, "{} track", "{} tracks"), Modifier.weight(1f).padding(start = if (glass) 12.dp else 0.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { player.clear() }) { Text(tr("Clear")) }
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
                        Modifier.padding(horizontal = 8.dp).size(20.dp)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .pointerInput(item.uid, state.items.size) {
                                detectDragGestures(
                                    onDragEnd = {
                                        val target = (i + (offset / rowHeight).roundToInt()).coerceIn(0, state.items.lastIndex)
                                        offset = 0f
                                        if (target != i) player.move(i, target)
                                    },
                                    onDragCancel = { offset = 0f },
                                ) { change, amount -> change.consume(); offset += amount.y }
                            },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    Modifier.onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = offset },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!glass) handle()
                    TrackRow(
                        item.track, null, i == state.index, onClick = { player.jumpTo(i) },
                        actions = listOf(
                            ItemAction(tr("Remove")) { player.remove(i) },
                            ItemAction(tr("Move up")) { player.move(i, i - 1) },
                            ItemAction(tr("Move down")) { player.move(i, i + 1) },
                        ), modifier = Modifier.weight(1f), showAlbum = false, glass = glass,
                    )
                    // The full player keeps "Remove" in the menu of the row.
                    if (glass) handle() else IconButton(onClick = { player.remove(i) }) { Icon(Icons.Default.Close, tr("Remove")) }
                }
            }
        }
    }
}

/** Details of the current track, its qualities, its chapters and the sleep timer. */
@Composable
internal fun TrackDetails(player: PlayerController, glass: Boolean = false) {
    val state by player.state.collectAsState()
    val track = state.loadedTrack ?: state.current?.track
    if (track == null) {
        Text(tr("Nothing is playing"), Modifier.padding(16.dp))
        return
    }
    Column(
        Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(if (glass) 12.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (glass) {
            Text(tr("Track details"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Detail(tr("Album"), track.album?.title)
            Detail(tr("Artist"), track.artists.joinToString(", ") { it.name })
            Detail(tr("Genres"), track.genres.joinToString())
            Detail(tr("Source / quality"), state.streamLabel)
            Detail("ISRC", track.isrc)
        } else {
            Cover(track.cover, 320.dp)
            Text(track.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(track.artists.joinToString(", ") { it.name })
            track.album?.let { Text(tr("Album: {}", it.title)) }
            if (track.genres.isNotEmpty()) Text(tr("Genres: {}", track.genres.joinToString()))
            track.isrc?.let { Text("ISRC: $it") }
        }
        track.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        val servers = track.servers
        if (servers.size > 1) {
            Text(tr("Source / quality"), fontWeight = FontWeight.SemiBold)
            servers.forEachIndexed { i, s ->
                FilterChip(selected = i == state.serverIndex, onClick = { player.changeServer(i) }, label = { Text(s.title ?: "Quality ${s.quality}") })
            }
        }
        Chapters(player)
        SleepTimer(player)
    }
}

/** One line of the details: label on the left, value on the right; nothing when there is no value. */
@Composable
private fun Detail(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, Modifier.width(120.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f))
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SleepTimer(player: PlayerController) {
    val state by player.state.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.sleepTimerEndsAt) {
        while (state.sleepTimerEndsAt != null) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) }
    }
    Text(tr("Sleep timer"), fontWeight = FontWeight.SemiBold)
    val endsAt = state.sleepTimerEndsAt
    Text(
        when {
            state.sleepAtEndOfTrack -> tr("Stops at the end of this track")
            endsAt != null -> tr("Stops in {}", dev.echodesktop.app.ui.components.formatDuration((endsAt - now).coerceAtLeast(0)))
            else -> tr("Off")
        },
        style = MaterialTheme.typography.bodySmall,
    )
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = endsAt == null && !state.sleepAtEndOfTrack, onClick = { player.setSleepTimer(null) }, label = { Text(tr("Off")) })
        listOf(15, 30, 45, 60, 90, 120).forEach { m ->
            FilterChip(selected = false, onClick = { player.setSleepTimer(m * 60_000L) }, label = { Text("$m min") })
        }
        FilterChip(selected = state.sleepAtEndOfTrack, onClick = { player.sleepAtEndOfTrack() }, label = { Text(tr("End of track")) })
        var time by remember { mutableStateOf("") }
        val wait = dev.echodesktop.core.playback.SleepClock.delayUntil(time)
        androidx.compose.material3.OutlinedTextField(
            time, { time = it.take(5) }, modifier = Modifier.width(110.dp), singleLine = true, placeholder = { Text("23:30") },
        )
        FilterChip(selected = false, enabled = wait != null, onClick = {
            dev.echodesktop.core.playback.SleepClock.delayUntil(time)?.let { player.setSleepTimer(it) }
        }, label = { Text(tr("At this time")) }, modifier = Modifier.align(Alignment.CenterVertically))
    }
}

/** Chapter list: click to jump; the current chapter is highlighted; "ask" chapters offer a skip button. */
@Composable
private fun Chapters(player: PlayerController) {
    val state by player.state.collectAsState()
    if (state.chapters.isEmpty()) return
    val engine by player.engineState.collectAsState()
    val current = state.chapterAt(state.positionMs(engine))
    Text(tr("Chapters"), fontWeight = FontWeight.SemiBold)
    if (current != null && current.skipType == dev.brahmkshatriya.echo.common.models.Chapter.SkipType.ASK) {
        val next = current.endTime ?: state.chapters.firstOrNull { it.startTime > current.startTime }?.startTime
        if (next != null) TextButton(onClick = { player.seekTo(next) }) { Text(tr("Skip") + " « ${current.name} »") }
    }
    state.chapters.forEach { c ->
        TextButton(onClick = { player.seekTo(c.startTime) }) {
            Text(
                "${dev.echodesktop.app.ui.components.formatDuration(c.startTime)}  ${c.name}",
                fontWeight = if (c == current) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}
