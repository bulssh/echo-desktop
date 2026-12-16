package dev.echodesktop.app.ui.components

import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Track

/** Actions offered in the context menu (right click, long press or Menu key). */
data class ItemAction(val label: String, val run: () -> Unit)

fun formatDuration(ms: Long?): String {
    if (ms == null || ms < 0) return ""
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard(item: EchoMediaItem, onClick: () -> Unit, actions: List<ItemAction>) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ContextMenuArea(items = { actions.map { ContextMenuItem(it.label, it.run) } }) {
        Column(
            Modifier.width(160.dp).clip(RoundedCornerShape(12.dp))
                .hoverable(interaction)
                .combinedClickable(onClick = onClick, onLongClick = { actions.firstOrNull()?.run?.invoke() })
                .padding(8.dp),
        ) {
            Cover(item.cover, 144.dp, circle = item is Artist, modifier = if (hovered) Modifier.padding(0.dp) else Modifier)
            Spacer(Modifier.padding(top = 6.dp))
            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            item.subtitleWithE?.let {
                Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    index: Int?,
    isCurrent: Boolean,
    onClick: () -> Unit,
    actions: List<ItemAction>,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ContextMenuArea(items = { actions.map { ContextMenuItem(it.label, it.run) } }) {
        Row(
            modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .hoverable(interaction)
                .combinedClickable(onClick = onClick)
                .then(if (hovered) Modifier.padding(0.dp) else Modifier)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (index != null) {
                Text("${index + 1}", modifier = Modifier.widthIn(min = 28.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Cover(track.cover, 44.dp)
            Column(Modifier.weight(1f)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal)
                val subtitle = track.subtitle ?: track.artists.joinToString(", ") { it.name }
                if (subtitle.isNotBlank()) {
                    Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(formatDuration(track.duration), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ErrorBox(error: Throwable, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr(friendlyTitle(error)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        Text(errorText(error), style = MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onRetry != null) {
                androidx.compose.material3.OutlinedButton(onClick = onRetry) { Text(tr("Retry")) }
            }
            // "Log in" / "Log in again" straight from the error, like the Android app.
            val login = loginTarget(error)
            val openLogin = LocalLoginHandler.current
            if (login != null) {
                androidx.compose.material3.Button(onClick = { openLogin(login) }) {
                    Text(tr(if (error is dev.echodesktop.core.extensions.AppException.Unauthorized) "Log in again" else "Log in"))
                }
            }
        }
    }
}

/** Opens the login page of an extension; provided by the main window. */
val LocalLoginHandler = androidx.compose.runtime.staticCompositionLocalOf<(dev.brahmkshatriya.echo.common.models.Metadata) -> Unit> { {} }

/** The extension to log in to when [error] means "not logged in" (searched through the causes). */
fun loginTarget(error: Throwable): dev.brahmkshatriya.echo.common.models.Metadata? =
    generateSequence(error) { it.cause }.filterIsInstance<dev.echodesktop.core.extensions.AppException.LoginRequired>().firstOrNull()?.extension

/** The error's message, translated for the errors the application itself words. */
fun errorText(error: Throwable): String = when (error) {
    is dev.echodesktop.core.extensions.AppException.Unauthorized -> tr("Session expired in {}", error.extension.name)
    is dev.echodesktop.core.extensions.AppException.LoginRequired -> tr("Login required in {}", error.extension.name)
    else -> error.message ?: error.javaClass.simpleName
}

fun friendlyTitle(error: Throwable): String = when {
    error is dev.echodesktop.core.extensions.AppException.Unauthorized -> "Session expired"
    error is dev.echodesktop.core.extensions.AppException.LoginRequired -> "Login required"
    error is dev.echodesktop.core.extensions.AppException.NotSupported -> "Not supported"
    generateSequence(error) { it.cause }.any { it is java.net.UnknownHostException || it is java.net.ConnectException } ->
        "No internet connection"
    generateSequence(error) { it.cause }.any { it is java.net.SocketTimeoutException } -> "The server did not answer"
    generateSequence(error) { it.cause }.any { it is LinkageError } -> "This extension is not compatible with this version"
    else -> "Something went wrong"
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, onMore: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onMore != null) {
            Text(tr("See all"), color = MaterialTheme.colorScheme.primary, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onMore).padding(8.dp))
        }
    }
}
