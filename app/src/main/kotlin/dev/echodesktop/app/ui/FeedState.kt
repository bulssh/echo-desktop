package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.models.Shelf
import dev.echodesktop.core.telemetry.Telemetry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Tab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/**
 * Loads a [Feed] page by page for the UI. Every failure is captured in [error]
 * (shown with a retry button) instead of propagating.
 */
class FeedState<T : Any>(
    private val scope: CoroutineScope,
    /** Told about each page received: whether it is the first one, its items and the delay (debug telemetry). */
    private val onPage: (first: Boolean, page: List<T>, ms: Long) -> Unit = { _, _, _ -> },
    /** Puts the items received so far in the order to show; the flag tells whether there are more to come. */
    private val arrange: ((items: List<T>, more: Boolean) -> List<T>)? = null,
    private val loadFeed: suspend () -> Feed<T>,
) {
    private val log = LoggerFactory.getLogger(FeedState::class.java)
    var tabs by mutableStateOf<List<Tab>>(emptyList())
        private set
    var selectedTab by mutableStateOf<Tab?>(null)
        private set
    val items = mutableStateListOf<T>()
    var buttons by mutableStateOf<Feed.Buttons?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var hasMore by mutableStateOf(false)
        private set

    private var feed: Feed<T>? = null
    private var paged: PagedData<T>? = null
    private var continuation: String? = null

    /** In the order of the source, for [arrange]. */
    private val received = mutableListOf<T>()
    private var job: Job? = null

    private var refreshes: Int? = null
    private var loadedAt = 0L

    /** Whether a page that comes back can show what it had, instead of asking for it again. */
    val isFresh: Boolean get() = items.isNotEmpty() && error == null && System.nanoTime() - loadedAt < FRESH_NS

    /** Loads it the first time, then for each new [refreshes]. */
    fun loadFor(refreshes: Int) {
        if (this.refreshes == refreshes) return
        this.refreshes = refreshes
        load()
    }

    fun load() {
        loadedAt = System.nanoTime()
        job?.cancel()
        items.clear()
        error = null
        job = scope.launch {
            guarded {
                val f = withContext(Dispatchers.IO) { loadFeed() }
                feed = f
                tabs = f.notSortTabs
                // A refresh keeps the open tab when the feed still has it.
                selectTabInternal(f.notSortTabs.find { it.id == selectedTab?.id } ?: f.notSortTabs.firstOrNull())
            }
        }
    }

    fun selectTab(tab: Tab) {
        if (tab == selectedTab) return
        job?.cancel()
        job = scope.launch { guarded { selectTabInternal(tab) } }
    }

    private suspend fun selectTabInternal(tab: Tab?) {
        val f = feed ?: return
        selectedTab = tab
        items.clear()
        // The one of the tab before.
        error = null
        val data = withContext(Dispatchers.IO) { f.getPagedData(tab) }
        buttons = data.buttons
        paged = data.pagedData
        continuation = null
        hasMore = true
        loadPage()
    }

    fun loadMore() {
        if (isLoading || !hasMore || error != null) return
        job = scope.launch { guarded { loadPage() } }
    }

    /** When the page being waited for was asked. */
    private var askedAt = 0L

    private suspend fun loadPage() {
        val p = paged ?: return
        val first = continuation == null
        if (first) received.clear()
        val page = withContext(Dispatchers.IO) { p.loadPage(continuation) }
        continuation = page.continuation
        hasMore = page.continuation != null
        if (arrange == null) {
            items += page.data
        } else {
            received += page.data
            val shown = arrange.invoke(received, hasMore)
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot { items.clear(); items += shown }
        }
        val ms = (System.nanoTime() - askedAt) / 1_000_000
        Telemetry.event("feed.page") {
            this["items"] = page.data.size; this["first"] = first; this["more"] = hasMore; this["tab"] = selectedTab?.title
            if (first) this["contents"] = page.data.take(LOGGED_SECTIONS).map { (it as? Shelf)?.title ?: it::class.simpleName }
            // Not the order of the source: the sections as they are on screen.
            if (arrange != null) this["shown"] = items.take(LOGGED_SECTIONS).map { (it as? Shelf)?.title }
            durationMs = ms
        }
        onPage(first, page.data, ms)
    }

    /** From where it failed: the whole feed, the tab or only its next page. */
    fun retry() {
        if (feed == null) return load()
        error = null
        job?.cancel()
        job = scope.launch { guarded { if (items.isEmpty()) selectTabInternal(selectedTab) else loadPage() } }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        isLoading = true
        askedAt = System.nanoTime()
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is VirtualMachineError && e !is OutOfMemoryError && e !is StackOverflowError) throw e
            log.warn("Feed loading failed", e)
            Telemetry.event("feed.error") {
                this["first"] = items.isEmpty()
                ok = false
                error = e
                durationMs = (System.nanoTime() - askedAt) / 1_000_000
            }
            error = e
            hasMore = false
        } finally {
            isLoading = false
        }
    }

    private companion object {
        const val LOGGED_SECTIONS = 20
        private const val FRESH_NS = 30L * 60 * 1_000_000_000
    }
}
