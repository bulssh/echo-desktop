package dev.echodesktop.app.ui.screens

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.helpers.PagedData
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeedData
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Tab
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.app.LikedTracks
import dev.echodesktop.app.LikedTracks.playlistTracks
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    private class Library(private val tabs: Map<String, List<Shelf>>) : LibraryFeedClient, ExtensionClient {
        override suspend fun loadLibraryFeed() = Feed(tabs.keys.map { Tab(it, it) }) { tab -> PagedData.Single { tabs.getValue(tab!!.id) }.toFeedData() }
        override suspend fun getSettingItems() = emptyList<Setting>()
        override fun setSettings(settings: Settings) = Unit
    }

    private fun extension(vararg tabs: Pair<String, List<Shelf>>) = MusicExtension(
        Metadata("x", "", ImportType.File, ExtensionType.MUSIC, "deezer", "Deezer", "1", "", "t"), Injectable({ Library(mapOf(*tabs)) }, emptyList()),
    )

    @Test
    fun `a library without the playlist of loved tracks gives one made of these tracks`() = runBlocking {
        val songs = listOf("1", "2", "3").map { Track(it, it) }
        val ext = extension("playlists" to listOf(Playlist("a", "Mix", true).toShelf()), "tracks" to songs.map { it.toShelf() })
        val loved = DeezerHome.loved(ext)!!
        assertTrue(LikedTracks.owns(loved))
        assertEquals(listOf("1", "2", "3"), ext.playlistTracks(loved).getOrThrow().map { it.id })
        assertEquals(listOf(loved.id, "a"), shown(DeezerHome.withLoved(listOf(playlists("Playlists suivies", "a")), loved).single()))
        // The real one, when Deezer has it in the section, is shown once and not twice.
        assertEquals(listOf("loved", "a"), shown(DeezerHome.withLoved(listOf(playlists("Playlists suivies", "a", "loved")), loved).single()))
        assertEquals("x", DeezerHome.loved(extension("playlists" to listOf(Playlist("x", "Loved Tracks", true).toShelf()), "tracks" to emptyList()))?.id)
        assertNull(DeezerHome.loved(extension("playlists" to emptyList())))
    }
}
