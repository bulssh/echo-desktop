package dev.echodesktop.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.FeedState
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.formatDuration
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.extensions.ExtensionCalls.getIf

@Composable
fun NoExtension(onOpenExtensions: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("No music extension enabled", style = MaterialTheme.typography.headlineSmall)
        Text("Echo is a player: install an extension (.eapk) or use the built-in Offline extension for your local files.")
        Button(onClick = onOpenExtensions) { Text("Manage extensions") }
    }
}

@Composable
fun ExtensionFeedScreen(
    extension: MusicExtension,
    actions: AppActions,
    currentTrackId: String?,
    title: String,
    loader: suspend MusicExtension.() -> Result<Feed<Shelf>>,
) {
    val scope = rememberCoroutineScope()
    val state = remember(extension.id, title) { FeedState(scope) { extension.loader().getOrThrow() } }
    LaunchedEffect(state) { state.load() }
    FeedView(state, extension.id, actions, currentTrackId, header = {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
    })
}

@Composable
fun HomeScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?) =
    ExtensionFeedScreen(extension, actions, currentTrackId, "Home") { getAs<HomeFeedClient, Feed<Shelf>> { loadHomeFeed() } }

@Composable
fun LibraryScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?) =
    ExtensionFeedScreen(extension, actions, currentTrackId, "Library") { getAs<LibraryFeedClient, Feed<Shelf>> { loadLibraryFeed() } }

@Composable
fun SearchScreen(extension: MusicExtension, actions: AppActions, currentTrackId: String?, history: List<String>, onSearched: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var submitted by remember(extension.id) { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { if (it.length <= 500) query = it },
            singleLine = true,
            placeholder = { Text("Search in ${extension.name}") },
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus).onPreviewKeyEvent {
                if (it.key == Key.Enter && query.isNotBlank()) { submitted = query.trim(); onSearched(query.trim()); true } else false
            },
        )
        val q = submitted
        if (q == null) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                history.take(15).forEach { h ->
                    OutlinedButton(onClick = { query = h; submitted = h }) { Text(h) }
                }
            }
        } else {
            val scope = rememberCoroutineScope()
            val state = remember(extension.id, q) { FeedState(scope) { extension.getAs<SearchFeedClient, Feed<Shelf>> { loadSearchFeed(q) }.getOrThrow() } }
            LaunchedEffect(state) { state.load() }
            FeedView(state, extension.id, actions, currentTrackId)
        }
    }
}

@Composable
fun FeedPageScreen(extensionId: String, title: String, feed: Feed<Shelf>, actions: AppActions, currentTrackId: String?) {
    val scope = rememberCoroutineScope()
    val state = remember(feed) { FeedState(scope) { feed } }
    LaunchedEffect(state) { state.load() }
    FeedView(state, extensionId, actions, currentTrackId, header = {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
    })
}

/** Album, artist, playlist, radio or user page. */
@Composable
fun MediaScreen(extension: MusicExtension, item: EchoMediaItem, actions: AppActions, currentTrackId: String?) {
    val scope = rememberCoroutineScope()
    var loaded by remember(item) { mutableStateOf(item) }
    var tracks by remember(item) { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(item) {
        val full = when (item) {
            is Album -> extension.getIf<AlbumClient, EchoMediaItem> { loadAlbum(item) }
            is Playlist -> extension.getIf<PlaylistClient, EchoMediaItem> { loadPlaylist(item) }
            is Artist -> extension.getIf<ArtistClient, EchoMediaItem> { loadArtist(item) }
            is Radio -> extension.getIf<RadioClient, EchoMediaItem> { loadRadio(item) }
            else -> Result.success(item)
        }.getOrNull()
        if (full != null) loaded = full
        tracks = actions.loadTracks(extension.id, loaded)
    }
    val state = remember(item) {
        FeedState<Shelf>(scope) {
            val current = loaded
            val feed = when (current) {
                is Album -> extension.getIf<AlbumClient, Feed<Shelf>?> { loadFeed(current) }.getOrThrow()
                is Playlist -> extension.getIf<PlaylistClient, Feed<Shelf>?> { loadFeed(current) }.getOrThrow()
                is Artist -> extension.getIf<ArtistClient, Feed<Shelf>> { loadFeed(current) }.getOrThrow()
                else -> null
            }
            feed ?: emptyList<Shelf>().toFeed()
        }
    }
    LaunchedEffect(state) { state.load() }
    FeedView(state, extension.id, actions, currentTrackId, header = {
        Column {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Bottom) {
                Cover(loaded.cover, 200.dp, circle = loaded is Artist)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(loaded.javaClass.simpleName.uppercase(), style = MaterialTheme.typography.labelMedium)
                    Text(loaded.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    loaded.subtitleWithE?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    loaded.description?.takeIf { it.isNotBlank() }?.let { Text(it.take(400), style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val list = tracks.orEmpty()
                        Button(onClick = { actions.playTracks(extension.id, list, 0, loaded) }, enabled = list.isNotEmpty()) { Text("Play") }
                        OutlinedButton(onClick = { actions.playTracks(extension.id, list, 0, loaded, shuffle = true) }, enabled = list.isNotEmpty()) { Text("Shuffle") }
                        if (loaded.isRadioSupported) OutlinedButton(onClick = { actions.actionsFor(extension.id, loaded).find { it.label == "Start radio" }?.run?.invoke() }) { Text("Radio") }
                    }
                }
            }
            tracks?.let { list ->
                val total = list.sumOf { it.duration ?: 0 }
                if (list.isNotEmpty()) Text("${list.size} tracks · ${formatDuration(total)}", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                list.forEachIndexed { i, t ->
                    dev.echodesktop.app.ui.components.TrackRow(t, i, t.id == currentTrackId,
                        onClick = { actions.playTracks(extension.id, list, i, loaded) },
                        actions = actions.actionsFor(extension.id, t), modifier = Modifier.padding(horizontal = 8.dp))
                }
            } ?: Box(Modifier.fillMaxWidth().padding(16.dp))
        }
    })
}
