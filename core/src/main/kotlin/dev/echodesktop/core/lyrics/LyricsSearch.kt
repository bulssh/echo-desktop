package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.clients.LyricsSearchClient
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException

/** One answer of a lyrics extension, shown to the user who chooses among them. */
class LyricsChoice(internal val extension: Extension<*>, internal val lyrics: Lyrics) {
    val source: String get() = extension.name
    val title: String get() = lyrics.title
    val subtitle: String? get() = lyrics.subtitle
}

/** Lyrics searched by hand, when the automatic choice is wrong or empty. Only empty answers are left out: the user decides. */
object LyricsSearch {
    private const val PER_SOURCE = 20
    private const val MAX_CAUSES = 8

    /** Answers of [source] for [query], or for the track itself when the extension has no text search. */
    suspend fun search(source: Extension<*>, extensionId: String, track: Track, query: String): List<LyricsChoice> {
        val byText = source.getIf<LyricsSearchClient, List<Lyrics>> {
            searchLyrics(query).pagedDataOfFirst().loadPage(null).data
        }.getOrNull()
        val found = byText?.takeIf { it.isNotEmpty() } ?: source.getIf<LyricsClient, List<Lyrics>> {
            searchTrackLyrics(extensionId, track).pagedDataOfFirst().loadPage(null).data
        }.getOrNull()
        // Some databases have no list: they repeat the question as their only answer, before they know whether they have the song.
        found?.singleOrNull()?.takeIf { it.lyrics == null }?.let { return listOfNotNull(loaded(source, it)?.let { full -> LyricsChoice(source, full) }) }
        return found.orEmpty().take(PER_SOURCE).map { LyricsChoice(source, it) }
    }

    private suspend fun loaded(source: Extension<*>, answer: Lyrics): Lyrics? =
        source.getIf<LyricsClient, Lyrics> { loadLyrics(answer) }.getOrNull()
            ?.takeIf { full -> full.lyrics?.toLines()?.any { it.text.isNotBlank() } == true }

    /** Whether [problem] comes from the network, and not from a source without these lyrics. */
    fun isNoAnswer(problem: Throwable): Boolean =
        generateSequence(problem) { it.cause }.take(MAX_CAUSES).any { it is IOException || it is TimeoutCancellationException }

    /** Text of [choice]; its timings are dropped when they run past the end of the track. */
    suspend fun load(choice: LyricsChoice, durationMs: Long?): Result<FoundLyrics?> =
        choice.extension.getAs<LyricsClient, Lyrics> {
            if (choice.lyrics.lyrics == null) loadLyrics(choice.lyrics) else choice.lyrics
        }.map { loaded ->
            loaded.lyrics?.toLines()?.takeIf { lines -> lines.any { it.text.isNotBlank() } }
                ?.let { FoundLyrics(choice.source, it, loaded.lyrics?.toWords()).checked(durationMs) }
        }
}
