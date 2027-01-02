package dev.echodesktop.app.ui.screens

import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.components.MediaCard
import dev.echodesktop.app.ui.components.SectionTitle
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.core.library.Pin

/** What can be shown now of the things pinned to the home page: those of an extension that is there. */
@Composable
internal fun rememberPins(actions: AppActions): List<Pin> {
    var pins by remember(actions) { mutableStateOf(actions.lastPins) }
    LaunchedEffect(actions) { actions.followPins { pins = it; actions.lastPins = it } }
    return pins
}

/** The pinned covers side by side, from every source together: the same row on the home page of each. */
@Composable
internal fun PinnedRow(pins: List<Pin>, actions: AppActions) = Column(Modifier.padding(bottom = 16.dp)) {
    SectionTitle(tr("Pinned"))
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(if (Look.material3) 12.dp else 18.dp)) {
        itemsIndexed(pins, key = { _, pin -> pin.key }) { place, pin ->
            val item = pin.item
            val play = { if (item is Track) actions.playTracks(pin.extensionId, listOf(item), 0, null) else actions.playItem(pin.extensionId, item) }
            MediaCard(
                item, onClick = { actions.open(pin.extensionId, item) }, actions = remember(pin) { actions.actionsFor(pin.extensionId, item) },
                width = 132.dp, place = place, extensionId = pin.extensionId, onPlay = play,
            )
        }
    }
}
