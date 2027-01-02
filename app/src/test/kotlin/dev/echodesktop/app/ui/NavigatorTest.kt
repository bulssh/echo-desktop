package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Shelf
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class NavigatorTest {
    private fun page(name: String) = Screen.FeedPage("x", name, emptyList<Shelf>().toFeed())
    private fun Navigator.held(screen: Screen, key: Any = "a", good: Boolean = true) = memoryOf(screen).keep("feed", key, { _: Any -> good }) { Any() }

    @Test
    fun `going back finds the page as it was left`() {
        val navigator = Navigator()
        val first = page("first")
        val home = navigator.held(Screen.Home)
        navigator.open(first)
        val under = navigator.held(first)
        navigator.open(page("second"))
        navigator.back()
        assertSame(under, navigator.held(first))
        navigator.back()
        assertSame(home, navigator.held(Screen.Home))
        navigator.forward()
        assertNotSame(under, navigator.held(first))
    }

    @Test
    fun `another source, something too old or a tab touched again start anew`() {
        val navigator = Navigator()
        val home = navigator.held(Screen.Home)
        assertNotSame(home, navigator.held(Screen.Home, good = false))
        val again = navigator.held(Screen.Home)
        assertNotSame(again, navigator.held(Screen.Home, key = "b"))
        val last = navigator.held(Screen.Home, key = "b")
        navigator.root(Screen.Home)
        assertSame(last, navigator.held(Screen.Home, key = "b"))
        navigator.open(page("first"))
        navigator.root(Screen.Home)
        assertNotSame(last, navigator.held(Screen.Home, key = "b"))
        assertEquals(1, navigator.depth)
    }
}
