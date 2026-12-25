package dev.echodesktop.app.ui.player

import dev.echodesktop.app.ui.components.ConfirmButton
import dev.echodesktop.app.ui.components.EchoField
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.Spinner
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.core.lyrics.LyricsChoice
import dev.echodesktop.core.lyrics.LyricsSearch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Search of other lyrics for [track], when the ones found by themselves are wrong or missing. */
@Composable
internal fun LyricsPicker(
    sources: List<Extension<*>>, extensionId: String, track: Track, durationMs: Long?,
    onChosen: suspend (FoundLyrics) -> Unit, onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val first = remember(track.id) { listOfNotNull(track.title, track.artists.firstOrNull()?.name).joinToString(" ") }
    var query by remember(track.id) { mutableStateOf(first) }
    var submitted by remember(track.id) { mutableStateOf(first) }
    var results by remember(track.id) { mutableStateOf<List<LyricsChoice>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(track.id, submitted) {
        results = null
        results = coroutineScope {
            sources.filter { it.isEnabled }.map { async { LyricsSearch.search(it, extensionId, track, submitted) } }.awaitAll().flatten()
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Choose other lyrics")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EchoField(
                    query, { if (it.length <= 300) query = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                            if (query.isNotBlank()) submitted = query.trim()
                            true
                        } else false
                    },
                )
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                val list = results
                when {
                    sources.none { it.isEnabled } -> Text(tr("No lyrics extension is enabled."))
                    list == null -> Spinner(Modifier.padding(8.dp), tag = "lyrics picker")
                    list.isEmpty() -> Text(tr("No lyrics found"))
                    else -> LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(list) { choice ->
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    problem = null
                                    scope.launch {
                                        LyricsSearch.load(choice, durationMs)
                                            .onSuccess { found ->
                                                if (found == null) problem = tr("This result has no text.") else { onChosen(found); onClose() }
                                            }
                                            .onFailure { problem = tr("These lyrics cannot be loaded: {}", it.message) }
                                    }
                                }.padding(vertical = 8.dp),
                            ) {
                                Text(choice.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(choice.subtitle?.takeIf { it.isNotBlank() }, choice.source).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { ConfirmButton(enabled = query.isNotBlank(), onClick = { submitted = query.trim() }) { Text(tr("Search")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel")) } },
    )
}
