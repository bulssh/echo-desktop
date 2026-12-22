package dev.echodesktop.app.ui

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
    private var job: Job? = null

    fun load() {
        job?.cancel()
        items.clear()
        error = null
        job = scope.launch {
            guarded {
                val f = withContext(Dispatchers.IO) { loadFeed() }
                feed = f
                tabs = f.notSortTabs
                selectTabInternal(f.notSortTabs.firstOrNull())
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

    private suspend fun loadPage() {
        val p = paged ?: return
        val page = withContext(Dispatchers.IO) { p.loadPage(continuation) }
        items += page.data
        continuation = page.continuation
        hasMore = page.continuation != null
    }

    fun retry() = if (feed == null) load() else { error = null; loadMore() }

    private suspend fun guarded(block: suspend () -> Unit) {
        isLoading = true
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is VirtualMachineError && e !is OutOfMemoryError && e !is StackOverflowError) throw e
            log.warn("Feed loading failed", e)
            error = e
            hasMore = false
        } finally {
            isLoading = false
        }
    }
}
