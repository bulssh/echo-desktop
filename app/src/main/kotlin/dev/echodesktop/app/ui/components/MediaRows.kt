package dev.echodesktop.app.ui.components

import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.rowShape
import androidx.compose.ui.graphics.Shape
import dev.echodesktop.app.ui.PageMargin
import androidx.compose.foundation.layout.height
import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.hover
import dev.echodesktop.app.ui.selected
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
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
fun MediaCard(
    item: EchoMediaItem, onClick: () -> Unit, actions: List<ItemAction>, width: Dp = 172.dp, place: Int? = null, extensionId: String? = null, onPlay: (() -> Unit)? = null,
) {
    if (Look.material3) return ShapedCard(item, onClick, actions, width, place, extensionId, onPlay)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val shape = if (item is Artist) artistShape(item) else Corners.Card
    ContextMenuArea(items = { actions.menuItems() }) {
        Column(
            Modifier.width(width).clip(Corners.Card)
                .hoverable(interaction)
                .combinedClickable(onClick = onClick, onLongClick = if (IS_DESKTOP) ({ actions.firstOrNull()?.run?.invoke() }) else null),
        ) {
            Box {
                Cover(PlaylistCovers.coverOf(extensionId, item), width, circle = item is Artist, shape = shape, name = (item as? Track)?.stationName)
                if (hovered) {
                    Box(Modifier.matchParentSize().clip(shape)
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

/** Round picture of an artist; in the Material 3 look, always the same shape for the same artist. */
fun artistShape(item: EchoMediaItem): Shape {
    if (!Look.material3) return Corners.Pill
    val shapes = listOf(Shapes3.Cookie12, Shapes3.Sunny, Shapes3.Cookie7, Shapes3.Cookie6)
    return shapes[Math.floorMod(item.title.hashCode(), shapes.size)]
}

/** In a narrow window the album leaves its place to the title. */
@Composable
private fun hasRoomForAlbum() = LocalWindowInfo.current.containerDpSize.width >= 600.dp

/** Column headers of a track table (#, title, album, duration). */
@Composable
fun TrackTableHeader(modifier: Modifier = Modifier, showAlbum: Boolean = true) {
    if (Look.material3) return Spacer(modifier.height(8.dp))
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("#", Modifier.width(38.dp), color = muted, fontSize = TextSize.Small, textAlign = TextAlign.Center)
            Text(tr("Title"), Modifier.weight(1f).padding(start = 12.dp), color = muted, fontSize = TextSize.Small)
            if (showAlbum && hasRoomForAlbum()) Text(tr("Album"), Modifier.weight(0.5f), color = muted, fontSize = TextSize.Small)
            Text(tr("Duration"), Modifier.width(56.dp), color = muted, fontSize = TextSize.Small, textAlign = TextAlign.End)
            Spacer(Modifier.width(44.dp))
        }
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
    /** Off in a queue: no column for the number. */
    numbered: Boolean = true,
    /** Ends of the list, rounder in the Material 3 look. */
    first: Boolean = index == 0,
    last: Boolean = false,
    /** Whether the heart of the row is filled; null for no heart. */
    favourite: Boolean? = null,
    onFavourite: () -> Unit = {},
    /** Takes the place of the duration. */
    end: String? = null,
    /** Before the cover, inside the row. */
    leading: (@Composable () -> Unit)? = null,
    /** In place of the duration, inside the row. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    ContextMenuArea(items = { actions.menuItems() }) {
        Column(modifier.fillMaxWidth().then(if (Look.material3) Modifier.padding(bottom = 2.dp) else Modifier)) {
            Row(
                Modifier.fillMaxWidth().clip(if (!Look.material3) Corners.Item else if (isCurrent) Corners.Card else rowShape(first, last))
                    .background(if (isCurrent) colors.selected else if (hovered) colors.hover else if (Look.material3) colors.surfaceContainer else Color.Transparent)
                    .hoverable(interaction)
                    .combinedClickable(onClick = onClick)
                    .padding(horizontal = if (Look.material3) 12.dp else 8.dp, vertical = if (Look.material3) 8.dp else 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading?.invoke()
                if (numbered) Box(Modifier.width(if (IS_DESKTOP) 38.dp else 28.dp), contentAlignment = Alignment.Center) {
                    when {
                        hovered -> Icon(LineIcons.Play, tr("Play"), Modifier.size(14.dp), tint = colors.onSurface)
                        isCurrent -> Icon(if (Look.material3) LineIcons.Music else LineIcons.Volume, null, Modifier.size(if (Look.material3) 20.dp else 15.dp), tint = colors.onSurface)
                        index != null -> Text("${index + 1}", fontSize = TextSize.Detail, color = colors.onSurfaceVariant)
                    }
                }
                Row(Modifier.weight(1f).padding(start = if (numbered) 12.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(track.shownCover(), if (Look.material3) 44.dp else 40.dp, shape = Corners.Item, whole = track.isStation, name = track.stationName)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Body,
                            fontWeight = FontWeight.SemiBold)
                        val subtitle = track.subtitle ?: track.artists.joinToString(", ") { it.name }
                        if (subtitle.isNotBlank()) {
                            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = TextSize.Detail, color = colors.onSurfaceVariant)
                        }
                    }
                }
                if (numbered && LocalAvailability.current.isLocal(track)) {
                    Icon(if (Look.material3) Signs.Offline else LineIcons.Check, tr("Local"), Modifier.padding(end = 10.dp).size(if (Look.material3) 20.dp else 14.dp), tint = colors.onSurfaceVariant)
                }
                if (showAlbum && hasRoomForAlbum()) {
                    Text(track.album?.title.orEmpty(), Modifier.weight(0.5f).padding(end = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = TextSize.Detail, color = colors.onSurfaceVariant)
                }
                if (favourite != null) {
                    RoundButton(
                        if (favourite) LineIcons.HeartFilled else LineIcons.Heart, tr(if (favourite) "Remove from favourites" else "Add to favourites"),
                        size = if (Look.material3) 40.dp else 30.dp, iconSize = if (Look.material3) 22.dp else 18.dp, onClick = onFavourite,
                    )
                }
                // In the narrow panel of a queue, the menu takes the place of the duration while the pointer is on the row.
                val shared = IS_DESKTOP && !numbered && trailing == null
                // A live station has no duration: its heart takes the place.
                if (trailing != null) trailing() else if (shared && (hovered || menu)) Unit else if (favourite == null || track.duration != null) Text(end ?: formatDuration(track.duration), if (IS_DESKTOP) Modifier.width(56.dp) else Modifier.padding(start = 8.dp), fontSize = TextSize.Detail, color = colors.onSurfaceVariant,
                    textAlign = TextAlign.End)
                // On a phone the menu opens with a long press.
                if (IS_DESKTOP && (!shared || hovered || menu)) Box(Modifier.width(if (shared) 56.dp else 44.dp), contentAlignment = Alignment.CenterEnd) {
                    if (actions.isNotEmpty() && (hovered || menu)) {
                        RoundButton(LineIcons.More, tr("More"), size = 30.dp, iconSize = 18.dp) { menu = true }
                    }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        actions.filterNot { it.isSeparator }.forEach { a ->
                            DropdownMenuItem(text = { MenuText(menuLabel(a.label, a.liveLabel)) }, leadingIcon = a.icon?.let { i -> { Icon(i, null, Modifier.size(17.dp)) } }, onClick = { menu = false; a.run() })
                        }
                    }
                }
            }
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
                SecondaryButton(onClick = onRetry) { Text(tr("Retry")) }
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
    Row(modifier.fillMaxWidth().padding(start = PageMargin, end = if (IS_DESKTOP) 24.dp else 6.dp, top = 18.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = if (IS_DESKTOP) 1 else 2, overflow = TextOverflow.Ellipsis)
        if (onMore != null) {
            Row(
                Modifier.clip(Corners.Pill).clickable(onClick = onMore).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("See all"), style = MaterialTheme.typography.labelLarge)
                Icon(LineIcons.Right, null, Modifier.size(15.dp).padding(start = 4.dp), tint = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
