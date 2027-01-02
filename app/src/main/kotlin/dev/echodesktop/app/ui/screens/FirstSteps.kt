package dev.echodesktop.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.platform.pickFolder
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.Screen
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.ui.m3.ServiceBadge
import dev.echodesktop.app.ui.rowShape

/** The home page while Echo has no music: where it can come from, one button for each way. */
@Composable
internal fun FirstSteps(actions: AppActions) {
    val services by actions.toConnect.collectAsState(emptyList())
    Column(Modifier.padding(horizontal = PageMargin, vertical = 24.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(tr("Add your music"), style = MaterialTheme.typography.headlineMedium)
        Text(
            tr("Echo plays your own files and the music of the services that you connect."), Modifier.padding(top = 6.dp, bottom = 18.dp),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (IS_DESKTOP) Step(OfflineExtension.metadata.name, OfflineExtension.ID, tr("Music files on this computer"), first = true, last = services.isEmpty()) {
            Button(onClick = { pickFolder(tr("Choose a music folder"), actions::addMusicFolder) }) { Text(tr("Choose a music folder"), maxLines = 1) }
        }
        services.forEachIndexed { i, service ->
            Step(service.name, service.id, service.name, first = !IS_DESKTOP && i == 0, last = i == services.lastIndex) {
                Button(onClick = { actions.navigator.open(Screen.Login(service.type, service.id)) }) { Text(tr("Log in"), maxLines = 1) }
            }
        }
        SecondaryButton(onClick = { actions.navigator.root(Screen.Extensions) }, modifier = Modifier.padding(top = 18.dp)) { Text(tr("Manage extensions")) }
    }
}

@Composable
internal fun Step(source: String, id: String, label: String, first: Boolean, last: Boolean, button: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(rowShape(first, last)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 20.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    ServiceBadge(source, id, 44.dp)
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    button()
}
