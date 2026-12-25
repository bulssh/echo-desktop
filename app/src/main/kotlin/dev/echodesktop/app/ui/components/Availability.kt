package dev.echodesktop.app.ui.components

import dev.echodesktop.app.ui.TextSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Tones

/** What is on disk: downloaded track ids and the ids of downloaded albums / playlists. */
data class Availability(val tracks: Set<String> = emptySet(), val collections: Set<String> = emptySet()) {
    fun isLocal(id: String, collection: Boolean) = if (collection) id in collections else id in tracks

    /** Downloaded, or a file of the local library (Offline extension, also inside Unified). */
    fun isLocal(item: dev.brahmkshatriya.echo.common.models.EchoMediaItem) =
        item.extras[dev.echodesktop.app.builtin.OfflineExtension.KEY_LOCAL] == "true" ||
            isLocal(item.id, item !is dev.brahmkshatriya.echo.common.models.Track)
}

val LocalAvailability = compositionLocalOf { Availability() }

/** "Local" (green check) or "Not downloaded" (cloud), under cards and in track rows. */
@Composable
fun AvailabilityLabel(local: Boolean, modifier: Modifier = Modifier) {
    val tint = if (local) Tones.Green else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(if (local) LineIcons.Check else LineIcons.Cloud, null, Modifier.size(12.dp), tint = tint)
        Text(if (local) tr("Local") else tr("Not downloaded"), fontSize = TextSize.Small, color = tint, maxLines = 1)
    }
}
