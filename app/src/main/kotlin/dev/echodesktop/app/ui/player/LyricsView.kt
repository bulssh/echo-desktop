package dev.echodesktop.app.ui.player

import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import dev.echodesktop.core.playback.PlayerController

/** Turns any lyric format into timed lines (null times for plain lyrics). */
fun Lyrics.Lyric.toLines(): List<Lyrics.Item> = when (this) {
    is Lyrics.Simple -> text.lines().map { Lyrics.Item(it, -1, -1) }
    is Lyrics.Timed -> list
    is Lyrics.WordByWord -> list.mapNotNull { words ->
        if (words.isEmpty()) null else Lyrics.Item(words.joinToString("") { it.text }, words.first().startTime, words.last().endTime)
    }
}

/** Index of the line being sung at [positionMs], or -1. */
fun currentLine(lines: List<Lyrics.Item>, positionMs: Long): Int =
    lines.indexOfLast { it.startTime in 0..positionMs }

@Composable
fun LyricsView(player: PlayerController, sources: List<Extension<*>>) {
    val state by player.state.collectAsState()
    val engine by player.engineState.collectAsState()
    val item = state.current
    val track = state.loadedTrack ?: item?.track
    var lines by remember(track?.id) { mutableStateOf<List<Lyrics.Item>?>(null) }
    var loading by remember(track?.id) { mutableStateOf(true) }
    var source by remember(track?.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(track?.id, sources.map { it.id }) {
        loading = true
        lines = null
        if (track == null || item == null) { loading = false; return@LaunchedEffect }
        // The playing extension first, then lyrics extensions in priority order.
        val ordered = sources.sortedBy { if (it.id == item.extensionId) 0 else 1 }
        for (ext in ordered) {
            val found = ext.getIf<LyricsClient, List<Lyrics.Item>?> {
                val first = searchTrackLyrics(item.extensionId, track).pagedDataOfFirst().loadPage(null).data.firstOrNull()
                    ?: return@getIf null
                val full = if (first.lyrics == null) loadLyrics(first) else first
                full.lyrics?.toLines()
            }.getOrNull()
            if (!found.isNullOrEmpty()) { lines = found; source = ext.name; break }
        }
        loading = false
    }

    val current = lines?.let { currentLine(it, engine.positionMs) } ?: -1
    val listState = rememberLazyListState()
    LaunchedEffect(current) { if (current > 2) runCatching { listState.animateScrollToItem(current - 2) } }

    when {
        loading -> CircularProgressIndicator(Modifier.padding(24.dp))
        lines == null -> Text(tr("No lyrics found"), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> Column {
            source?.let { Text(tr("Lyrics from {}", it), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall) }
            LazyColumn(state = listState) {
                itemsIndexed(lines!!) { i, line ->
                    Text(
                        line.text,
                        modifier = Modifier.fillMaxWidth().clickable(enabled = line.startTime >= 0) { player.seekTo(line.startTime) }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (i == current) FontWeight.Bold else FontWeight.Normal,
                        color = if (i == current) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = if (current >= 0 && i < current) 0.5f else 0.85f),
                    )
                }
            }
        }
    }
}
