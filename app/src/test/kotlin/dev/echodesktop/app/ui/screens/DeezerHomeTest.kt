package dev.echodesktop.app.ui.screens

import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class DeezerHomeTest {
    private fun arranged(vararg titles: String, more: Boolean = false) =
        DeezerHome.arrange(titles.map { Shelf.Category(it, it) }, more).map { it.title }

    @Test
    fun `new releases take the place of Flow, which goes last`() {
        assertEquals(
            listOf("Récents", "Nouveautés pour toi", "Playlists pour toi", "Charts", "Flow, la bande-son de tes émotions"),
            arranged("Récents", "Flow, la bande-son de tes émotions", "Playlists pour toi", "Nouveautés pour toi", "Charts"),
        )
    }

    @Test
    fun `Flow waits for the last page`() {
        assertEquals(listOf("Playlists", "Charts"), arranged("Flow", "Playlists", "Charts", more = true))
        assertEquals(listOf("Playlists", "Charts", "Flow"), arranged("Flow", "Playlists", "Charts"))
    }

    @Test
    fun `other titles stay in place`() {
        assertEquals(listOf("Flowers", "New releases for you", "B"), arranged("Flowers", "New releases for you", "B"))
        assertEquals(listOf("New releases for you", "B", "Flow"), arranged("New releases for you", "Flow", "B"))
    }

    private fun playlists(title: String, vararg ids: String) = Shelf.Lists.Items(title, title, ids.map { Playlist(it, if (it == "loved") "Coups de cœur" else it, false) })
    private fun shown(shelf: Shelf) = (shelf as Shelf.Lists.Items).list.map { it.id }

    @Test
    fun `loved tracks come first among the followed playlists`() {
        val loved = Playlist("loved", "Coups de cœur", true)
        fun first(vararg ids: String, known: Playlist? = loved) = shown(DeezerHome.withLoved(listOf(playlists("Playlists suivies", *ids)), known).single())
        assertEquals(listOf("loved", "a", "b"), first("a", "loved", "b"))
        assertEquals(listOf("loved", "a", "b"), first("a", "b"))
        assertEquals(listOf("loved", "a"), first("a", "loved", known = null))
        assertEquals(listOf("a", "b"), first("a", "b", known = null))
        assertEquals(listOf("a"), shown(DeezerHome.withLoved(listOf(playlists("Charts", "a")), loved).single()))
    }
}
