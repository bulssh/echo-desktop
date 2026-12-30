package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import java.text.Normalizer

/** Keeps what matches a text typed by the user in a page: each word, in any order, whatever the case and the accents. */
class ShelfFilter(query: String) {
    private val words = wordsOf(query)

    fun matches(text: String): Boolean = plain(text).let { found -> words.all { it in found } }

    private fun matches(item: EchoMediaItem) = matches(
        if (item is Track && item.artists.isNotEmpty()) item.title + " " + item.artists.joinToString(" ") { it.name } else item.title,
    )

    /** Shelves left with nothing disappear. */
    fun apply(shelves: List<Shelf>): List<Shelf> = if (words.isEmpty()) shelves else shelves.mapNotNull { shelf ->
        when (shelf) {
            is Shelf.Item -> shelf.takeIf { matches(it.media) }
            is Shelf.Category -> shelf.takeIf { matches(it.title) }
            is Shelf.Lists.Items -> shelf.copy(list = shelf.list.filter(::matches)).takeIf { it.list.isNotEmpty() }
            is Shelf.Lists.Tracks -> shelf.copy(list = shelf.list.filter(::matches)).takeIf { it.list.isNotEmpty() }
            is Shelf.Lists.Categories -> shelf.copy(list = shelf.list.filter { matches(it.title) }).takeIf { it.list.isNotEmpty() }
        }
    }

    companion object {
        private val SPACES = Regex("\\s+")
        private val MARKS = Regex("\\p{M}+")

        /** The words of [text] without their case and accents. */
        fun wordsOf(text: String): List<String> = plain(text).split(SPACES).filter { it.isNotEmpty() }

        private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(MARKS, "").lowercase()

        /** Tracks of [shelves], in their order, each once. */
        fun tracks(shelves: List<Shelf>): List<Track> = shelves.flatMap { shelf ->
            when (shelf) {
                is Shelf.Item -> listOfNotNull(shelf.media as? Track)
                is Shelf.Lists.Tracks -> shelf.list
                is Shelf.Lists.Items -> shelf.list.filterIsInstance<Track>()
                else -> emptyList()
            }
        }.distinctBy { it.id }

        /** How many things [shelves] hold that a user would look through. */
        fun size(shelves: List<Shelf>): Int = shelves.sumOf { if (it is Shelf.Lists<*>) it.list.size else 1 }
    }
}
