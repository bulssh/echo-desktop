package dev.echodesktop.app.ui.screens

import dev.brahmkshatriya.echo.common.models.Shelf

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

    private fun isFlow(title: String) = title.trim().let { it.equals("Flow", ignoreCase = true) || it.startsWith("Flow,", ignoreCase = true) || it.startsWith("Flow:", ignoreCase = true) || it.startsWith("Flow :", ignoreCase = true) }
}
