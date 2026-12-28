package dev.echodesktop.core.extensions

import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.slf4j.LoggerFactory

/**
 * Reads every page of a list. Some services never say that a list is over: they name the same next page again and
 * again, or go on with tracks already given. The `loadAll` of the extension API then fills the memory until Echo freezes.
 */
object WholeList {
    private val log = LoggerFactory.getLogger(WholeList::class.java)

    /** More than the longest playlists services allow. */
    const val MAX_TRACKS = 20_000

    /** A mix has no end: enough for the queue, which asks for another one later. */
    const val MAX_MIX = 200
    private const val MAX_PAGES = 1_000

    /** Pages in a row without a new track: one may only hold tracks that are twice in the list. */
    private const val MAX_STALE = 2

    suspend fun Feed<Track>.loadWhole(max: Int = MAX_TRACKS): List<Track> {
        val pages = pagedDataOfFirst()
        val tracks = ArrayList<Track>()
        val known = HashSet<String>()
        val asked = HashSet<String>()
        var next: String? = null
        var stale = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = pages.loadPage(next)
            val before = known.size
            page.data.forEach { known += it.id }
            stale = if (known.size == before) stale + 1 else 0
            if (stale < MAX_STALE) tracks += page.data
            next = page.continuation ?: return tracks
            val reason = when {
                !asked.add(next) -> "the same page is named again"
                stale >= MAX_STALE -> "nothing new comes any more"
                tracks.size >= max || asked.size >= MAX_PAGES -> "long enough"
                else -> null
            }
            if (reason != null) {
                log.info("List stopped after {} pages and {} tracks: {}", asked.size, tracks.size, reason)
                return if (tracks.size > max) tracks.subList(0, max).toList() else tracks
            }
        }
    }
}
