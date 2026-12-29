package dev.echodesktop.core.extensions

import dev.brahmkshatriya.echo.common.helpers.Page
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.extensions.WholeList.loadWhole
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class WholeListTest {
    private fun tracks(vararg ids: Int) = ids.map { Track("$it", "Track $it") }
    private fun feed(page: (Int) -> Page<Track>) = PagedData.Continuous { key -> page(key?.toInt() ?: 0) }.toFeed()

    @Test
    fun `a list is read to its end, tracks that are twice in it included`() = runTest {
        val all = feed { Page(tracks(it, 1), if (it < 4) "${it + 1}" else null) }.loadWhole()
        assertEquals(listOf(0, 1, 1, 1, 2, 1, 3, 1, 4, 1).map { "$it" }, all.map { it.id })
    }

    @Test
    fun `a page that names itself as the next one ends the list`() = runTest {
        var asked = 0
        val all = feed { asked++; Page(tracks(it), "1") }.loadWhole()
        assertEquals(listOf("0", "1"), all.map { it.id })
        assertEquals(2, asked)
    }

    @Test
    fun `new pages with the same tracks end the list`() = runTest {
        val all = feed { Page(tracks(1, 2), "${it + 1}") }.loadWhole()
        assertEquals(4, all.size)
        assertEquals(0, feed { Page(emptyList(), "${it + 1}") }.loadWhole().size)
    }

    @Test
    fun `an endless mix stops at the size asked for`() = runTest {
        assertEquals(25, feed { Page(tracks(it * 10, it * 10 + 1, it * 10 + 2), "${it + 1}") }.loadWhole(25).size)
    }
}
