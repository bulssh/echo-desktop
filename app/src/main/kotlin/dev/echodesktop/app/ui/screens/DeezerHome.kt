package dev.echodesktop.app.ui.screens

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.echodesktop.app.LikedTracks
import dev.echodesktop.app.ui.components.PlaylistCovers
import dev.echodesktop.core.extensions.ExtensionCalls.getIf

/** Home page of Deezer: the new releases take the place of the Flow moods, which go to the very end. */
internal object DeezerHome {
    /** Titles come in the language of the account; one that is not known here leaves its section where it is. */
    private val NEW_RELEASES = listOf("nouveautés pour toi", "nouveautés pour vous", "new releases for you")

    /** While there is [more] to load, the Flow section waits: it would not be the last one for long. */
    fun arrange(sections: List<Shelf>, more: Boolean): List<Shelf> {
        val at = sections.indexOfFirst { isFlow(it.title) }
        if (at < 0) return sections
        val flow = sections[at]
        val others = sections.toMutableList().apply { removeAt(at) }
        val new = others.indexOfFirst { it.title.trim().lowercase() in NEW_RELEASES }
        if (new > at) others.add(at, others.removeAt(new))
        return if (more) others else others + flow
    }

    /** Puts the [loved] tracks first among the followed playlists, whether or not Deezer has them there. */
    fun withLoved(sections: List<Shelf>, loved: Playlist?): List<Shelf> = sections.map { section ->
        if (section !is Shelf.Lists.Items || !isFollowed(section.title)) return@map section
        val first = section.list.find { isLoved(it, loved) } ?: loved ?: return@map section
        if (section.list.firstOrNull() == first) return@map section
        val list = listOf(first) + section.list.filterNot { isLoved(it, loved) }
        // The page behind "See all" holds the same playlists.
        section.copy(list = list, more = section.more?.let { list.map { item -> item.toShelf() }.toFeed() })
    }

    /**
     * The playlist that Deezer fills with the liked tracks. The extension does not mark it: its name does, in the library
     * of the account. Some accounts do not have it there: [LikedTracks] then makes one from the tab with these tracks.
     */
    suspend fun loved(extension: MusicExtension): Playlist? = extension.getIf<LibraryFeedClient, Playlist?> {
        val feed = loadLibraryFeed()
        val tab = feed.notSortTabs.find { it.id == "playlists" }
        val playlists = tab?.let { feed.getPagedData(it).pagedData.loadPage(null).data }.orEmpty().mapNotNull { (it as? Shelf.Item)?.media as? Playlist }
        val named = playlists.filter { isLoved(it, null) }
        named.find { it.isEditable } ?: named.firstOrNull() ?: playlists.find { it.isEditable && PlaylistCovers.isFavourites(it.title) }
            ?: LikedTracks.playlist().takeIf { LikedTracks.isIn(feed) }
    }.getOrNull()

    private fun isLoved(item: Any, loved: Playlist?) = item is Playlist && (if (loved != null && !LikedTracks.owns(loved)) item.id == loved.id else item.title.plain() in LOVED || LikedTracks.owns(item))

    private fun isFollowed(title: String) = title.plain() in FOLLOWED

    private fun String.plain() = trim().lowercase().replace("œ", "oe").replace('\u2019', '\'')

    /** Names that Deezer gives to the liked tracks, in the language of the account. */
    private val LOVED = setOf(
        "coups de coeur", "loved tracks", "favourite tracks", "favorite tracks", "lieblingstitel", "lieblingssongs", "canciones favoritas",
        "brani preferiti", "músicas favoritas", "favoriete nummers", "ulubione utwory",
    )
    private val FOLLOWED = setOf("playlists suivies", "followed playlists", "playlists you follow")

    private fun isFlow(title: String) = title.trim().let { it.equals("Flow", ignoreCase = true) || it.startsWith("Flow,", ignoreCase = true) || it.startsWith("Flow:", ignoreCase = true) || it.startsWith("Flow :", ignoreCase = true) }
}
