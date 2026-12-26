package dev.echodesktop.app.ui

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.components.ConfirmButton
import dev.echodesktop.app.ui.components.EchoField
import dev.echodesktop.core.telemetry.Telemetry
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.clients.PlaylistEditClient
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.AppContainer
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/** Runs a change of [playlist] between the "editor opened" and "editor closed" calls some extensions rely on. */
internal suspend fun PlaylistEditClient.editing(playlist: Playlist, tracks: List<Track>, change: suspend () -> Unit) {
    val listener = this as? dev.brahmkshatriya.echo.common.clients.PlaylistEditorListenerClient
    listener?.onEnterPlaylistEditor(playlist, tracks)
    try { change() } finally { listener?.onExitPlaylistEditor(playlist, tracks) }
}

sealed interface DialogRequest {
    data class AddToPlaylist(val extensionId: String, val item: EchoMediaItem) : DialogRequest
    data class CreatePlaylist(val extensionId: String, val thenAdd: EchoMediaItem? = null) : DialogRequest
    data class EditPlaylist(val extensionId: String, val playlist: Playlist, val onDone: () -> Unit) : DialogRequest
    data class Confirm(val title: String, val text: String, val action: () -> Unit) : DialogRequest
    data class InstallExtension(
        val name: String, val author: String, val type: String, val version: String, val installed: String?, val sha256: String,
        val answer: kotlinx.coroutines.CompletableDeferred<Boolean>,
    ) : DialogRequest
    data class TrackAudio(val extensionId: String, val track: Track) : DialogRequest
    data class DownloadQuality(val extensionId: String, val item: EchoMediaItem) : DialogRequest
    data class AddTracks(val extensionId: String, val playlist: Playlist, val tracks: List<Track>, val onDone: () -> Unit) : DialogRequest
}

@Composable
fun DialogHost(container: AppContainer, actions: AppActions) {
    val request by actions.dialog.collectAsState()
    val close = { actions.dialog.value = null }
    androidx.compose.runtime.DisposableEffect(request) {
        val shown = request?.let { it::class.simpleName }
        if (shown != null) Telemetry.event("ui.dialog") { this["dialog"] = shown; this["open"] = true }
        onDispose { if (shown != null) Telemetry.event("ui.dialog") { this["dialog"] = shown; this["open"] = false } }
    }
    when (val r = request) {
        null -> Unit
        is DialogRequest.Confirm -> AlertDialog(
            onDismissRequest = close,
            title = { Text(r.title) }, text = { Text(r.text) },
            confirmButton = { ConfirmButton(onClick = { close(); r.action() }) { Text(tr("OK")) } },
            dismissButton = { TextButton(onClick = close) { Text(tr("Cancel")) } },
        )
        is DialogRequest.InstallExtension -> InstallExtensionDialog(r, close)
        is DialogRequest.AddToPlaylist -> AddToPlaylistDialog(container, actions, r, close)
        is DialogRequest.CreatePlaylist -> PlaylistMetadataDialog(container, actions, r.extensionId, null, close) { created ->
            r.thenAdd?.let { actions.dialog.value = DialogRequest.AddToPlaylist(r.extensionId, it) }
            if (r.thenAdd == null && created != null) actions.navigator.open(Screen.Media(r.extensionId, created))
        }
        is DialogRequest.EditPlaylist -> PlaylistMetadataDialog(container, actions, r.extensionId, r.playlist, close) { r.onDone() }
        is DialogRequest.AddTracks -> AddTracksDialog(container, r, close)
        is DialogRequest.TrackAudio -> TrackAudioDialog(container.audio, r, close)
        is DialogRequest.DownloadQuality -> DownloadQualityDialog(container, actions, r, close)
    }
}

@Composable
private fun InstallExtensionDialog(r: DialogRequest.InstallExtension, close: () -> Unit) {
    // Closed in any other way (Escape, another dialog): not installed.
    androidx.compose.runtime.DisposableEffect(r) { onDispose { r.answer.complete(false) } }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr(if (r.installed == null) "Install {}?" else "Replace {}?", r.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Author: {}", r.author))
                Text(tr("Type: {}", tr(r.type.lowercase().replaceFirstChar { it.uppercase() })))
                Text(if (r.installed == null) tr("Version: {}", r.version) else tr("Version: {} (installed: {})", r.version, r.installed))
                Text("SHA-256 ${r.sha256}", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                Text(tr("Extensions run code on your computer: only install files you trust."))
            }
        },
        confirmButton = { ConfirmButton(onClick = { r.answer.complete(true); close() }) { Text(tr(if (r.installed == null) "Install" else "Replace")) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel")) } },
    )
}

/** Download quality picker: lists only the qualities the extension offers for this track. */
@Composable
private fun DownloadQualityDialog(container: AppContainer, actions: AppActions, r: DialogRequest.DownloadQuality, close: () -> Unit) {
    var options by remember { mutableStateOf<List<dev.echodesktop.core.downloads.DownloadQuality>?>(null) }
    var chosen by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(r) {
        val list = runCatching { container.downloads.availableQualities(r.extensionId, r.item) }.getOrDefault(emptyList())
        options = list
        chosen = list.firstOrNull()?.quality
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Download quality")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(r.item.title, maxLines = 1, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                val list = options
                when {
                    list == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        dev.echodesktop.app.ui.components.Spinner(Modifier.padding(end = 12.dp), tag = "dialog", size = 20.dp, strokeWidth = 2.dp)
                        Text(tr("Checking the available qualities…"))
                    }
                    list.isEmpty() -> Text(tr("The available qualities are not known: the best one will be downloaded."))
                    else -> {
                        if (r.item !is Track) {
                            Text(tr("Qualities available for the first track; each track uses the closest one it offers."),
                                style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                        }
                        list.forEach { q ->
                            Row(
                                Modifier.fillMaxWidth().then(if (Look.material3) choice(q == list.first(), q == list.last(), chosen == q.quality) else Modifier)
                                    .clickable { chosen = q.quality },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.RadioButton(chosen == q.quality, onClick = { chosen = q.quality })
                                Text(q.label)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            ConfirmButton(enabled = options != null, onClick = { close(); actions.startDownload(r.extensionId, r.item, chosen) }) {
                Text(tr("Download"))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel")) } },
    )
}

/** Playlist editor: search the extension and add tracks at the end of the playlist. */
@Composable
private fun AddTracksDialog(container: AppContainer, r: DialogRequest.AddTracks, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ext = container.extensions.music.value.find { it.id == r.extensionId }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Track>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var playlistTracks by remember { mutableStateOf(r.tracks) }
    var added by remember { mutableStateOf(0) }
    fun search() {
        val q = query.trim().takeIf { it.isNotEmpty() } ?: return
        searching = true
        scope.launch {
            ext?.getAs<dev.brahmkshatriya.echo.common.clients.SearchFeedClient, List<Track>> {
                val feed = loadSearchFeed(q)
                // Unified has one tab per service: the playlist can take tracks from all of them.
                val shelves = if (r.extensionId != dev.echodesktop.app.builtin.UnifiedExtension.ID) feed.getPagedData(feed.notSortTabs.firstOrNull()).pagedData.loadPage(null).data
                else searchAll(feed)
                shelves.flatMap { shelf ->
                    when (shelf) {
                        is dev.brahmkshatriya.echo.common.models.Shelf.Lists.Tracks -> shelf.list
                        is dev.brahmkshatriya.echo.common.models.Shelf.Lists.Items -> shelf.list.filterIsInstance<Track>()
                        is dev.brahmkshatriya.echo.common.models.Shelf.Item -> listOfNotNull(shelf.media as? Track)
                        else -> emptyList()
                    }
                }.distinctBy { it.id }.take(50)
            }?.onSuccess { results = it }?.onFailure { container.events.errors.emit(it) }
            searching = false
        }
    }
    AlertDialog(
        onDismissRequest = { close(); if (added > 0) r.onDone() },
        title = { Text(tr("Add tracks to") + " \"${r.playlist.title}\"") },
        text = {
            Column(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EchoField(
                    query, { if (it.length <= 500) query = it }, singleLine = true,
                    placeholder = { Text(tr("Search")) },
                    modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                        if (e.key == androidx.compose.ui.input.key.Key.Enter && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) { search(); true } else false
                    },
                )
                if (searching) dev.echodesktop.app.ui.components.Spinner(tag = "dialog search")
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    results.forEach { t ->
                        val inPlaylist = playlistTracks.any { it.id == t.id }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, maxLines = 1)
                                Text(t.artists.joinToString(", ") { it.name }, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                            TextButton(enabled = !inPlaylist, onClick = {
                                scope.launch {
                                    ext?.getAs<PlaylistEditClient, Unit> { editing(r.playlist, playlistTracks) { addTracksToPlaylist(r.playlist, playlistTracks, playlistTracks.size, listOf(t)) } }
                                        ?.onSuccess { playlistTracks = playlistTracks + t; added++; Telemetry.preference("playlist", true, r.extensionId, t) }
                                        ?.onFailure { container.events.errors.emit(it) }
                                }
                            }) { Text(if (inPlaylist) tr("Added") else tr("Add")) }
                        }
                    }
                }
            }
        },
        confirmButton = { ConfirmButton(onClick = { close(); if (added > 0) r.onDone() }) { Text(tr("Done")) } },
    )
}

/** First results of every tab at once; a tab that fails is left out unless they all do. */
private suspend fun searchAll(
    feed: dev.brahmkshatriya.echo.common.models.Feed<dev.brahmkshatriya.echo.common.models.Shelf>,
): List<dev.brahmkshatriya.echo.common.models.Shelf> = kotlinx.coroutines.supervisorScope {
    val results = feed.tabs.map { tab -> async { runCatching { feed.getPagedData(tab).pagedData.loadPage(null).data } } }.awaitAll()
    if (results.isNotEmpty() && results.all { it.isFailure }) results.first().getOrThrow()
    // One result of each service in turn, so that the first service does not fill the list.
    val lists = results.map { it.getOrNull().orEmpty() }
    (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
}

@Composable
private fun AddToPlaylistDialog(container: AppContainer, actions: AppActions, r: DialogRequest.AddToPlaylist, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ext = container.extensions.music.value.find { it.id == r.extensionId }
    var playlists by remember { mutableStateOf<List<Pair<Playlist, Boolean>>?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(r) {
        ext?.getAs<PlaylistEditClient, List<Pair<Playlist, Boolean>>> { listEditablePlaylists(r.item as? Track) }
            ?.onSuccess { playlists = it }?.onFailure { container.events.errors.emit(it); close() }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Add \"{}\" to playlists", r.item.title)) },
        text = {
            val list = playlists
            if (list == null) dev.echodesktop.app.ui.components.Spinner(tag = "dialog list")
            else Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                TextButton(onClick = { actions.dialog.value = DialogRequest.CreatePlaylist(r.extensionId, r.item) }) { Text(tr("+ New playlist")) }
                list.forEach { (p, contains) ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !contains) {
                        selected = if (p.id in selected) selected - p.id else selected + p.id
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(contains || p.id in selected, onCheckedChange = null, enabled = !contains)
                        Text(p.title + if (contains) "  (already added)" else "")
                    }
                }
            }
        },
        confirmButton = {
            ConfirmButton(enabled = selected.isNotEmpty() && !busy, onClick = {
                busy = true
                scope.launch {
                    val tracks = actions.loadTracks(r.extensionId, r.item).orEmpty()
                    val targets = playlists.orEmpty().map { it.first }.filter { it.id in selected }
                    targets.forEach { p ->
                        ext?.getAs<PlaylistEditClient, Unit> {
                            val loaded = loadPlaylist(p)
                            val existing = loadTracks(loaded).loadAll()
                            editing(loaded, existing) { addTracksToPlaylist(loaded, existing, existing.size, tracks) }
                        }?.onSuccess { tracks.forEach { t -> Telemetry.preference("playlist", true, r.extensionId, t) } }
                            ?.onFailure { container.events.errors.emit(it) }
                    }
                    container.events.messages.emit(Message(trCount(targets.size, "Added to {} playlist", "Added to {} playlists")))
                    close()
                }
            }) { Text(tr("Add")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel")) } },
    )
}

@Composable
private fun PlaylistMetadataDialog(
    container: AppContainer, actions: AppActions, extensionId: String, existing: Playlist?, close: () -> Unit, onDone: (Playlist?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var cover by remember { mutableStateOf<java.io.File?>(null) }
    val ext = container.extensions.music.value.find { it.id == extensionId }
    val canEditPrivacy = actions.client(extensionId) is dev.brahmkshatriya.echo.common.clients.PlaylistEditPrivacyClient
    var isPrivate by remember { mutableStateOf(existing?.isPrivate ?: true) }
    val canEditCover = actions.client(extensionId) is dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr(if (existing == null) "New playlist" else "Edit playlist")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EchoField(title, { if (it.length <= 200) title = it }, label = { Text(tr("Name")) }, singleLine = true)
                EchoField(description, { if (it.length <= 2000) description = it }, label = { Text(tr("Description")) })
                if (canEditPrivacy) {
                    Row(Modifier.fillMaxWidth().clickable { isPrivate = !isPrivate }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(isPrivate, onCheckedChange = null)
                        Text(tr("Private playlist"), Modifier.padding(start = 8.dp))
                    }
                }
                if (canEditCover) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        TextButton(onClick = {
                            scope.launch {
                                PlaylistCover.pick()?.onSuccess { cover = it }?.onFailure { container.events.errors.emit(it) }
                            }
                        }) { Text(tr("Change image…")) }
                        cover?.let { Text(tr("New image: {}", it.name), style = androidx.compose.material3.MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        },
        confirmButton = {
            ConfirmButton(enabled = title.isNotBlank(), onClick = {
                scope.launch {
                    val desc = description.ifBlank { null }
                    val result = if (existing == null) ext?.getAs<PlaylistEditClient, Playlist> { createPlaylist(title.trim(), desc) }
                    else ext?.getAs<PlaylistEditClient, Playlist> { editPlaylistMetadata(existing, title.trim(), desc); existing }
                    val changed = result?.getOrNull()?.takeIf { canEditPrivacy && it.isPrivate != isPrivate }
                    if (changed != null) {
                        ext?.getAs<dev.brahmkshatriya.echo.common.clients.PlaylistEditPrivacyClient, Unit> { setPrivacy(changed, isPrivate) }
                            ?.onFailure { container.events.errors.emit(it) }
                    }
                    val image = cover
                    val withCover = if (image != null && result?.isSuccess == true) {
                        val playlist = result.getOrThrow()
                        ext?.getAs<dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient, Playlist> {
                            editPlaylistCover(playlist, image); playlist
                        }?.also { image.delete() }
                    } else result
                    close()
                    withCover?.onSuccess { onDone(it) }?.onFailure { container.events.errors.emit(it) }
                }
            }) { Text(tr(if (existing == null) "Create" else "Save")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel")) } },
    )
}

/** Image chosen for a playlist cover: checked, then re-encoded as a clean JPEG (no metadata). */
private object PlaylistCover {
    private const val MAX_BYTES = 15L * 1024 * 1024
    private const val MAX_SIDE = 1500
    private val allowed = setOf("jpg", "jpeg", "png", "bmp", "gif")

    suspend fun pick(): Result<java.io.File>? {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, tr("Choose an image"), java.awt.FileDialog.LOAD).apply {
            setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in allowed }
            isVisible = true
        }
        val name = dialog.file ?: return null
        val source = java.io.File(dialog.directory, name)
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { convert(source) } }
    }

    private fun convert(source: java.io.File): java.io.File {
        require(source.extension.lowercase() in allowed) { "Unsupported image type" }
        require(source.length() in 1..MAX_BYTES) { "The image must be smaller than 15 MB" }
        val image = javax.imageio.ImageIO.read(source) ?: error("This file is not a readable image")
        val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(image.width, image.height))
        val w = (image.width * scale).toInt().coerceAtLeast(1)
        val h = (image.height * scale).toInt().coerceAtLeast(1)
        val rgb = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.color = java.awt.Color.BLACK
        g.fillRect(0, 0, w, h)
        g.drawImage(image, 0, 0, w, h, null)
        g.dispose()
        val out = java.io.File.createTempFile("echo-cover-", ".jpg").apply { deleteOnExit() }
        check(javax.imageio.ImageIO.write(rgb, "jpg", out)) { "Cannot encode the image" }
        return out
    }
}

/** One choice of a dialog in the Material 3 look: the rows nearly touch, the chosen one is round and filled. */
@Composable
private fun choice(first: Boolean, last: Boolean, chosen: Boolean): Modifier {
    val colors = androidx.compose.material3.MaterialTheme.colorScheme
    return Modifier.clip(if (chosen) Corners.Card else rowShape(first, last))
        .background(if (chosen) colors.primaryContainer else colors.surfaceContainerHighest).padding(horizontal = 4.dp, vertical = 4.dp)
}
