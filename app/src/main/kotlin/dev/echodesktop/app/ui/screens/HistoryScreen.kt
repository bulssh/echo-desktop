package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.listRoom
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.RowMargin
import dev.echodesktop.app.ui.components.SecondaryButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.LocalSongSearch
import dev.echodesktop.app.ui.SongSearch
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.components.ItemAction
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.TrackRow
import dev.echodesktop.app.platform.copyText
import dev.echodesktop.core.playback.HeardSong
import dev.echodesktop.core.playback.PlayerController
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
    val heard by player.heard.items.collectAsState()
    var radio by rememberSaveable { mutableStateOf(false) }
    if (radio) return HeardHistory(player, heard, actions) { radio = false }
    val entries by player.history.items.collectAsState()
    val days = remember(entries) { entries.groupBy { day(it.playedAt) } }
    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("History"), trCount(entries.size, "{} track listened to recently", "{} tracks listened to recently")) {
            if (entries.isNotEmpty()) SecondaryButton(onClick = { player.history.clear() }) { Text(tr("Clear history")) }
        }
        if (heard.isNotEmpty()) HistoryTabs(radio = false) { radio = it }
        if (entries.isEmpty()) {
            Text(tr("The tracks you play will appear here."), color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = PageMargin))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = RowMargin), contentPadding = listRoom()) {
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

/** The tracks played, or the songs that stations announced. */
@Composable
private fun HistoryTabs(radio: Boolean, onRadio: (Boolean) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
        ChoiceChip(!radio, { onRadio(false) }, { Text(tr("Tracks"), maxLines = 1) })
        ChoiceChip(radio, { onRadio(true) }, { Text(tr("Heard on the radio"), maxLines = 1) })
    }

@Composable
internal fun HeardHistory(player: PlayerController, heard: List<HeardSong>, actions: AppActions, onTracks: () -> Unit) {
    val days = remember(heard) { heard.groupBy { day(it.heardAt) } }
    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("History"), trCount(heard.size, "{} track listened to recently", "{} tracks listened to recently")) {
            if (heard.isNotEmpty()) SecondaryButton(onClick = { player.heard.clear() }) { Text(tr("Clear history")) }
        }
        HistoryTabs(radio = true) { if (!it) onTracks() }
        if (heard.isEmpty()) {
            Text(tr("The songs that stations announce will appear here."), color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = PageMargin, vertical = 12.dp))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = RowMargin), contentPadding = listRoom()) {
            days.forEach { (label, list) ->
                item(key = "day-$label") {
                    Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 6.dp))
                }
                itemsIndexed(list) { row, entry ->
                    HeardRow(entry, first = row == 0, last = row == list.lastIndex, onStation = { actions.playTracks(entry.station.extensionId, listOf(entry.station.track), 0, null) })
                }
            }
        }
    }
}

/** A song heard on the radio: a click looks for it in the music service. [onStation] plays the station again; null on its own page. */
@Composable
internal fun HeardRow(entry: HeardSong, first: Boolean, last: Boolean, onStation: (() -> Unit)?) {
    val song = entry.song
    val search = LocalSongSearch.current
    TrackRow(
        Track(
            "heard", song.title, artists = listOfNotNull(song.artist).map { Artist("", it) }, cover = song.cover ?: entry.station.track.cover,
            album = Album("", entry.station.track.title),
        ),
        null, isCurrent = false, onClick = { search?.run?.invoke(song.query) },
        actions = heardActions(entry, search, onStation),
        showAlbum = onStation != null, numbered = false, first = first, last = last,
        end = heardTime(entry),
    )
}

internal fun heardActions(entry: HeardSong, search: SongSearch?, onStation: (() -> Unit)?): List<ItemAction> = listOfNotNull(
    search?.let { ItemAction(tr("Search in {}", it.source), LineIcons.Search) { it.run(entry.song.query) } },
    onStation?.let { ItemAction(tr("Play the station"), LineIcons.Radio, run = it) },
    ItemAction(tr("Copy artist and title"), LineIcons.Link) { copyText(listOfNotNull(entry.song.artist, entry.song.title).joinToString(" - ")) },
)

internal fun heardTime(entry: HeardSong): String = timeFormat.format(Instant.ofEpochMilli(entry.heardAt).atZone(ZoneId.systemDefault()))

private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

private fun day(at: Long): String {
    val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when (date) {
        today -> tr("Today")
        today.minusDays(1) -> tr("Yesterday")
        else -> date.format(dateFormat)
    }
}
