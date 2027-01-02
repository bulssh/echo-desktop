package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeedData
import dev.brahmkshatriya.echo.common.models.Tab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FeedStateTest {
    private val good = Tab("good", "Good")
    private val broken = Tab("broken", "Broken")
    private var down = true

    private fun feed(vararg tabs: Tab) = Feed(tabs.toList()) { tab ->
        PagedData.Single { if (tab == broken && down) error("server down") else listOf(tab!!.id) }.toFeedData()
    }

    private fun state(vararg tabs: Tab) = FeedState(CoroutineScope(Dispatchers.Default.limitedParallelism(1))) { feed(*tabs) }.apply { load() }

    private fun waitUntil(condition: () -> Boolean) = runBlocking { withTimeout(5000) { while (!condition()) delay(5) } }

    @Test
    fun `the error of a tab does not follow on the next one`() {
        val state = state(broken, good)
        waitUntil { state.error != null }
        state.selectTab(good)
        waitUntil { state.items.toList() == listOf("good") }
        assertNull(state.error)
    }

    @Test
    fun `a tab that failed can be tried again`() {
        val state = state(good, broken)
        waitUntil { state.items.isNotEmpty() }
        state.selectTab(broken)
        waitUntil { state.error != null && !state.isLoading }
        assertNotNull(state.error)
        down = false
        state.retry()
        waitUntil { state.items.isNotEmpty() }
        assertEquals(listOf("broken"), state.items.toList())
        assertNull(state.error)
    }
}
