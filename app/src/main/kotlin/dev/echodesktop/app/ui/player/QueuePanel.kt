package dev.echodesktop.app.ui.player

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.EchoField
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.LocalSongSearch
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.ui.screens.HeardRow
import dev.echodesktop.core.playback.HeardSongs.Companion.isSameAs
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.QueueItem

enum class SidePanelTab {
    Queue, Lyrics, Info;

    /** The tab to show: with [noLyrics] (a station), the queue takes their place. The tab that was chosen comes back with the next song. */
    fun shownFor(noLyrics: Boolean): SidePanelTab = if (noLyrics && this == Lyrics) Queue else this

    companion object {
        fun offered(noLyrics: Boolean): List<SidePanelTab> = if (noLyrics) entries - Lyrics else entries
    }
}

@Composable
fun QueuePanel(player: PlayerController, tab: SidePanelTab = SidePanelTab.Queue, onTab: (SidePanelTab) -> Unit = {}, lyrics: @Composable () -> Unit, onClose: () -> Unit) {
    val state = player.state.collectAsState().value
    val shown = tab.shownFor(state.noLyrics)
    val stationLook = state.isStation
    Column(Modifier.fillMaxSize().padding(start = 8.dp, end = 12.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Long words of some languages: the tabs scroll rather than push the close button out.
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                if (stationLook) StationTabs(player)
                else SidePanelTab.offered(state.noLyrics).forEach { t -> ChoiceChip(selected = shown == t, onClick = { onTab(t) }, label = { Text(tr(t.name), maxLines = 1) }) }
            }
            RoundButton(LineIcons.Close, tr("Close"), iconSize = 18.dp, onClick = onClose)
        }
        if (stationLook) StationPanel(player) else when (shown) {
            SidePanelTab.Queue -> QueueList(player)
            SidePanelTab.Lyrics -> lyrics()
            SidePanelTab.Info -> TrackDetails(player)
        }
    }
}

/** Details of the current track, its qualities, its chapters and the sleep timer. */
@Composable
internal fun TrackDetails(player: PlayerController) {
    val state by player.state.collectAsState()
    val track = state.loadedTrack ?: state.current?.track
    if (track == null) {
        Text(tr("Nothing is playing"), Modifier.padding(16.dp))
        return
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(tr("Track details"), style = MaterialTheme.typography.titleLarge)
        (if (state.trackMix) "TrackMix" else state.current?.context?.title)?.let {
            Text(tr("Playing from {}", it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val song = state.onAir
        Detail(tr("Title"), song?.title ?: track.title)
        Detail(tr("Album"), track.album?.title)
        Detail(tr("Artist"), if (song != null) song.artist else track.artists.joinToString(", ") { it.name })
        if (song != null) Detail(tr("Station"), track.title)
        Detail(tr("Genres"), track.genres.joinToString())
        Detail(tr("Source / quality"), state.streamLabel)
        Detail("ISRC", track.isrc)
        track.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        val search = LocalSongSearch.current
        if (song != null && search != null) SecondaryButton(onClick = { search.run(song.query) }) { Text(tr("Search in {}", search.source)) }
        val servers = track.servers
        if (servers.size > 1) {
            Text(tr("Source / quality"), fontWeight = FontWeight.SemiBold)
            servers.forEachIndexed { i, s ->
                ChoiceChip(selected = i == state.serverIndex, onClick = { player.changeServer(i) }, label = { Text(s.title ?: "Quality ${s.quality}") })
            }
        }
        Chapters(player)
        SleepTimer(player)
        state.current?.takeIf { state.isStation }?.let { HeardHere(player, it) }
    }
}

/** Last songs that this station announced. */
@Composable
private fun HeardHere(player: PlayerController, station: QueueItem) {
    val heard by player.heard.items.collectAsState()
    val here = remember(heard, station.uid) { heard.filter { it.station.isSameAs(station) }.take(HEARD_SHOWN) }
    if (here.isEmpty()) return
    Text(tr("Heard on the radio"), fontWeight = FontWeight.SemiBold)
    Column { here.forEachIndexed { i, entry -> HeardRow(entry, first = i == 0, last = i == here.lastIndex, onStation = null) } }
}

private const val HEARD_SHOWN = 20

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
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        ChoiceChip(selected = endsAt == null && !state.sleepAtEndOfTrack, onClick = { player.setSleepTimer(null) }, label = { Text(tr("Off")) })
        listOf(15, 30, 45, 60, 90, 120).forEach { m ->
            ChoiceChip(selected = false, onClick = { player.setSleepTimer(m * 60_000L) }, label = { Text("$m min") })
        }
        // A station never ends.
        if (!state.isStation) ChoiceChip(selected = state.sleepAtEndOfTrack, onClick = { player.sleepAtEndOfTrack() }, label = { Text(tr("End of track")) })
        var time by remember { mutableStateOf("") }
        val wait = dev.echodesktop.core.playback.SleepClock.delayUntil(time)
        EchoField(
            time, { time = it.take(5) }, modifier = Modifier.width(110.dp), singleLine = true, placeholder = { Text("23:30") },
        )
        ChoiceChip(selected = false, enabled = wait != null, onClick = {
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
