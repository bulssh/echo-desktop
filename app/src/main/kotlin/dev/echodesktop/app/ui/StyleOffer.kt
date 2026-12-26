package dev.echodesktop.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.m3.AppStyle
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.core.settings.KeyValueStore

/** Small notice of a new installation: keep the look it opened in, take the other one, or ignore the question. */
@Composable
fun StyleOffer(store: KeyValueStore, onRestart: () -> Unit, modifier: Modifier = Modifier) {
    val changes by store.changes.collectAsState()
    // A choice made in the settings is an answer too.
    val shown = remember(changes) { store.getBoolean(Look.KEY_OFFER) == true && Look.chosen(store) == Look.style }
    val colors = MaterialTheme.colorScheme
    val answer = { style: AppStyle? ->
        store.putBoolean(Look.KEY_OFFER, false)
        if (style != null && style != Look.style) {
            Look.choose(store, style)
            onRestart()
        }
    }
    AnimatedVisibility(shown, modifier, enter = slideInVertically { -it / 2 } + fadeIn(), exit = fadeOut()) {
        FlowRow(
            Modifier.padding(horizontal = 12.dp).shadow(6.dp, Corners.Card).clip(Corners.Card).background(colors.surfaceContainerHigh).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.widthIn(max = 300.dp).padding(end = 12.dp)) {
                Text(tr("Choose the style of Echo"), style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                Text(tr("Changing the style restarts Echo"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            AppStyle.entries.sortedByDescending { it == Look.style }.forEach { style -> TextButton(onClick = { answer(style) }) { Text(style.label) } }
            TextButton(onClick = { answer(null) }) { Text(tr("Ignore"), color = colors.onSurfaceVariant) }
        }
    }
}
