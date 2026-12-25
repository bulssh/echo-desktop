package dev.echodesktop.app.ui.components

import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ContextMenuArea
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Track

/** Actions offered in the context menu (right click, long press or Menu key). */
data class ItemAction(
    val label: String, val icon: ImageVector? = null, val destructive: Boolean = false,
    /** For an action that switches something: its exact name, once the current state is known. */
    val liveLabel: (suspend () -> String?)? = null,
    val run: () -> Unit,
) {
    val isSeparator get() = label.isEmpty()

    companion object {
        /** Thin line between groups of a context menu. */
        val Separator = ItemAction("") {}
    }
}

/** Context menu entries (icons and separators), without a separator at either end. */
fun List<ItemAction>.menuItems(): List<androidx.compose.foundation.ContextMenuItem> =
    dropWhile { it.isSeparator }.dropLastWhile { it.isSeparator }
        .map { IconMenuItem(it.label, it.icon, it.destructive, it.liveLabel, it.run) }

fun formatDuration(ms: Long?): String {
    if (ms == null || ms < 0) return ""
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Album, playlist or artist card: square cover, title, muted subtitle, play button on hover. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard(item: EchoMediaItem, onClick: () -> Unit, actions: List<ItemAction>, width: Dp = 172.dp, onPlay: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    ContextMenuArea(items = { actions.menuItems() }) {
        Column(
            Modifier.width(width).clip(RoundedCornerShape(6.dp))
                .hoverable(interaction)
                .combinedClickable(onClick = onClick, onLongClick = { actions.firstOrNull()?.run?.invoke() }),
        ) {
            Box {
                Cover(item.cover, width, circle = item is Artist, shape = RoundedCornerShape(5.dp))
                if (hovered) {
                    Box(Modifier.matchParentSize().clip(if (item is Artist) RoundedCornerShape(50) else RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.15f)))
                    if (onPlay != null) {
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(9.dp).size(40.dp).clip(CircleShape)
                                .background(colors.primary).clickable(onClick = onPlay),
                            contentAlignment = Alignment.Center,
                        ) { Icon(LineIcons.Play, tr("Play"), Modifier.size(18.dp), tint = colors.onPrimary) }
                    }
                }
            }
            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 10.dp))
            item.subtitleWithE?.let {
                Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
            }
            if (item is Track || item is dev.brahmkshatriya.echo.common.models.Album || item is dev.brahmkshatriya.echo.common.models.Playlist) {
                AvailabilityLabel(LocalAvailability.current.isLocal(item), Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** Column headers of a track table (#, title, album, duration). */
@Composable
fun TrackTableHeader(modifier: Modifier = Modifier, showAlbum: Boolean = true) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("#", Modifier.width(38.dp), color = muted, fontSize = 11.sp, textAlign = TextAlign.Center)
            Text(tr("Title"), Modifier.weight(1f).padding(start = 12.dp), color = muted, fontSize = 11.sp)
            if (showAlbum) Text(tr("Album"), Modifier.weight(0.5f), color = muted, fontSize = 11.sp)
            Text(tr("Duration"), Modifier.width(56.dp), color = muted, fontSize = 11.sp, textAlign = TextAlign.End)
            Spacer(Modifier.width(44.dp))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** One row of a track table: number, cover, title and artists, album, duration, menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    index: Int?,
    isCurrent: Boolean,
    onClick: () -> Unit,
    actions: List<ItemAction>,
    modifier: Modifier = Modifier,
    showAlbum: Boolean = true,
    /** Over a coloured background: see-through highlights (the current track included) and no line between rows. */
    glass: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    ContextMenuArea(items = { actions.menuItems() }) {
        Column(modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(if (glass) 10.dp else 4.dp))
                    .background(when {
                        glass && isCurrent -> Color.White.copy(alpha = 0.14f)
                        glass && hovered -> Color.White.copy(alpha = 0.1f)
                        hovered -> colors.surfaceContainer
                        else -> Color.Transparent
                    })
                    .hoverable(interaction)
                    .combinedClickable(onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!glass) Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) {
                    when {
                        hovered -> Icon(LineIcons.Play, tr("Play"), Modifier.size(14.dp), tint = colors.onSurface)
                        isCurrent -> Icon(LineIcons.Volume, null, Modifier.size(15.dp), tint = colors.primary)
                        index != null -> Text("${index + 1}", fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                }
                Row(Modifier.weight(1f).padding(start = if (glass) 0.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(track.cover, 38.dp, shape = RoundedCornerShape(4.dp))
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                            color = if (isCurrent) colors.primary else colors.onSurface, fontWeight = FontWeight(580))
                        val subtitle = track.subtitle ?: track.artists.joinToString(", ") { it.name }
                        if (subtitle.isNotBlank()) {
                            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                if (LocalAvailability.current.isLocal(track)) {
                    Icon(LineIcons.Check, tr("Local"), Modifier.padding(end = 10.dp).size(14.dp), tint = dev.echodesktop.app.ui.Tones.Green)
                }
                if (showAlbum) {
                    Text(track.album?.title.orEmpty(), Modifier.weight(0.5f).padding(end = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
                Text(formatDuration(track.duration), Modifier.width(56.dp), fontSize = 12.sp, color = colors.onSurfaceVariant,
                    textAlign = TextAlign.End)
                Box(Modifier.width(44.dp), contentAlignment = Alignment.CenterEnd) {
                    if (actions.isNotEmpty() && (hovered || menu)) {
                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(5.dp)).clickable { menu = true }, contentAlignment = Alignment.Center) {
                            Icon(LineIcons.More, tr("More"), Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        actions.filterNot { it.isSeparator }.forEach { a ->
                            DropdownMenuItem(text = { Text(menuLabel(a.label, a.liveLabel)) }, leadingIcon = a.icon?.let { i -> { Icon(i, null, Modifier.size(17.dp)) } }, onClick = { menu = false; a.run() })
                        }
                    }
                }
            }
            if (!glass) HorizontalDivider(color = colors.surfaceContainerHigh, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

@Composable
fun ErrorBox(error: Throwable, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    // "Login required" while an account is selected means the service dropped that account's
    // session (Deezer does this): say so, instead of contradicting the accounts page.
    val target = loginTarget(error)
    val expired = error is dev.echodesktop.core.extensions.AppException.Unauthorized ||
        (target != null && LocalSignedIn.current(target))
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (expired) tr("Session expired") else tr(friendlyTitle(error)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        Text(
            if (expired && target != null) tr("{} no longer accepts the saved session of your account. Log in again to continue.", target.name) else errorText(error),
            style = MaterialTheme.typography.bodySmall,
        )
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onRetry != null) {
                androidx.compose.material3.OutlinedButton(onClick = onRetry) { Text(tr("Retry")) }
            }
            // "Log in" / "Log in again" straight from the error, like the Android app.
            val login = loginTarget(error)
            val openLogin = LocalLoginHandler.current
            if (login != null) {
                androidx.compose.material3.Button(onClick = { openLogin(login) }) {
                    Text(tr(if (expired) "Log in again" else "Log in"))
                }
            }
        }
    }
}

/** True when an account is selected for this extension; provided by the main window. */
val LocalSignedIn = androidx.compose.runtime.staticCompositionLocalOf<(dev.brahmkshatriya.echo.common.models.Metadata) -> Boolean> { { false } }

/** Opens the login page of an extension; provided by the main window. */
val LocalLoginHandler = androidx.compose.runtime.staticCompositionLocalOf<(dev.brahmkshatriya.echo.common.models.Metadata) -> Unit> { {} }

/** The extension to log in to when [error] means "not logged in" (searched through the causes). */
fun loginTarget(error: Throwable): dev.brahmkshatriya.echo.common.models.Metadata? =
    generateSequence(error) { it.cause }.filterIsInstance<dev.echodesktop.core.extensions.AppException.LoginRequired>().firstOrNull()?.extension

/** The error's message, translated for the errors the application itself words. */
fun errorText(error: Throwable): String = when (error) {
    is dev.echodesktop.core.extensions.AppException.Unauthorized -> tr("Session expired in {}", error.extension.name)
    is dev.echodesktop.core.extensions.AppException.LoginRequired -> tr("Login required in {}", error.extension.name)
    // Java's own wording ("Cannot invoke … because … is null") means nothing to a listener; the log keeps it.
    is dev.echodesktop.core.extensions.AppException.Other ->
        if (error.cause.isDefect) tr("{} ran into an internal error", error.extension.name) else plainText(error)
    else -> plainText(error)
}

private fun plainText(error: Throwable) = error.message?.let(dev.echodesktop.app.i18n.I18n::message) ?: error.javaClass.simpleName

private val Throwable.isDefect: Boolean
    get() = this is NullPointerException || this is ClassCastException || this is IndexOutOfBoundsException || this is LinkageError

fun friendlyTitle(error: Throwable): String = when {
    error is dev.echodesktop.core.extensions.AppException.Unauthorized -> "Session expired"
    error is dev.echodesktop.core.extensions.AppException.LoginRequired -> "Login required"
    error is dev.echodesktop.core.extensions.AppException.NotSupported -> "Not supported"
    generateSequence(error) { it.cause }.any { it is java.net.UnknownHostException || it is java.net.ConnectException } ->
        "No internet connection"
    generateSequence(error) { it.cause }.any { it is java.net.SocketTimeoutException } -> "The server did not respond"
    generateSequence(error) { it.cause }.any { it is LinkageError } -> "This extension is not compatible with this version"
    else -> "Something went wrong"
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, onMore: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 32.dp, end = 24.dp, top = 18.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (onMore != null) {
            Row(
                Modifier.clip(RoundedCornerShape(5.dp)).clickable(onClick = onMore).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("See all"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(LineIcons.Right, null, Modifier.size(15.dp).padding(start = 4.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
