package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.security.SecretCipher
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Tracks, albums, artists… saved to the library on this computer, the latest first. [key] tells items apart. */
class SavedItems(file: File, cipher: SecretCipher? = null, private val key: (EchoMediaItem) -> String) {
    private val file = BackedUpFile(file, ListSerializer(EchoMediaItem.serializer()), cipher)
    private var loaded: List<EchoMediaItem>? = null

    @Synchronized
    fun all(): List<EchoMediaItem> = loaded ?: file.read().orEmpty().also { loaded = it }

    @Synchronized
    fun contains(item: EchoMediaItem): Boolean = key(item).let { wanted -> all().any { key(it) == wanted } }

    @Synchronized
    fun set(item: EchoMediaItem, saved: Boolean) {
        if (contains(item) == saved) return
        save(if (saved) listOf(item) + all() else all().filter { key(it) != key(item) })
    }

    /** Replaces the tracks for which [replacement] gives another one (a file that was moved). */
    @Synchronized
    fun replaceTracks(replacement: (Track) -> Track?) {
        val before = all()
        val after = before.map { item -> (item as? Track)?.let(replacement) ?: item }
        if (before.indices.any { before[it] !== after[it] }) save(after.distinctBy(key))
    }

    private fun save(items: List<EchoMediaItem>) {
        file.write(items)
        loaded = items
    }
}
