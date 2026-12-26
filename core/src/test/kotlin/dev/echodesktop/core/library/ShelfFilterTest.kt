package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShelfFilterTest {
    private fun titles(shelves: List<Shelf>) = shelves.flatMap { if (it is Shelf.Lists<*>) it.list.map { e -> if (e is Shelf.Category) e.title else (e as Track).title } else listOf(it.title) }

    @Test
    fun `every word counts, not the case, the accents or the order`() {
        val filter = ShelfFilter("  dance frequence ")
        assertTrue(filter.matches("Fréquence 3+ 90's DANCE"))
        assertFalse(filter.matches("Fréquence 3+ Collector"))
        assertTrue(ShelfFilter("3+ (90").matches("Fréquence 3+ (90's)")) // Not a regular expression.
    }

    @Test
    fun `lists keep what matches and empty ones go`() {
        val shelves = listOf(
            Shelf.Lists.Categories("c", "Countries", listOf(Shelf.Category("fr", "France"), Shelf.Category("pf", "French Polynesia"), Shelf.Category("it", "Italy"))),
            Shelf.Item(Track("1", "FranceFM")),
            Shelf.Lists.Tracks("t", "Top", listOf(Track("2", "Other"))),
            Shelf.Item(Track("3", "Song", artists = listOf(Artist("a", "France Someone")))),
        )
        assertEquals(listOf("France", "FranceFM", "Song"), titles(ShelfFilter("france").apply(shelves)))
        assertEquals(shelves, ShelfFilter("  ").apply(shelves))
        assertEquals(6, ShelfFilter.size(shelves))
        assertEquals(listOf("1", "2", "3"), ShelfFilter.tracks(shelves + shelves).map { it.id })
    }
}
