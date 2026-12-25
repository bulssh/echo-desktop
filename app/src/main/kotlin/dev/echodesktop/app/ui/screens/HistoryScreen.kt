package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.RowMargin
import dev.echodesktop.app.ui.components.SecondaryButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.components.TrackRow
import dev.echodesktop.core.playback.HistoryEntry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Listening history, grouped by day (today, yesterday, then dates). A click replays from there. */
@Composable
fun HistoryScreen(container: AppContainer, actions: AppActions, currentTrackId: String?) {
    val player = container.player
    if (player == null) {
        PageTitle(tr("History"), tr("Playback is not available"))
        return
    }
    val entries by player.history.items.collectAsState()
    val days = remember(entries) { entries.groupBy { day(it) } }
    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("History"), trCount(entries.size, "{} track listened to recently", "{} tracks listened to recently")) {
            if (entries.isNotEmpty()) SecondaryButton(onClick = { player.history.clear() }) { Text(tr("Clear history")) }
        }
        if (entries.isEmpty()) {
            Text(tr("The tracks you play will appear here."), color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = PageMargin))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = RowMargin)) {
            days.forEach { (label, list) ->
                item(key = "day-$label") {
                    Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 6.dp))
                }
                itemsIndexed(list, key = { _, it -> "${it.playedAt}-${it.item.uid}" }) { row, entry ->
                    val i = entries.indexOf(entry)
                    TrackRow(
                        entry.item.track, null, entry.item.track.id == currentTrackId,
                        onClick = {
                            // Replays the entries of this source from the clicked one (oldest last).
                            val same = entries.drop(i).filter { it.item.extensionId == entry.item.extensionId }.map { it.item.track }
                            actions.playTracks(entry.item.extensionId, same, 0, null)
                        },
                        actions = actions.actionsFor(entry.item.extensionId, entry.item.track),
                        first = row == 0, last = row == list.lastIndex,
                    )
                }
            }
        }
    }
}

private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

private fun day(entry: HistoryEntry): String {
    val date = Instant.ofEpochMilli(entry.playedAt).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when (date) {
        today -> tr("Today")
        today.minusDays(1) -> tr("Yesterday")
        else -> date.format(dateFormat)
    }
}
