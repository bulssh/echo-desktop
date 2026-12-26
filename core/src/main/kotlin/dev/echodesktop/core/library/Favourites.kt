package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.security.SecretCipher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.File
import java.security.MessageDigest

/**
 * Favourites of the sources that have no likes of their own (radio stations above all), kept on this
 * computer: one file per source in [dir], the latest first.
 *
 * The first call for a source reads its file: not to be made from the interface's thread.
 */
class Favourites(private val dir: File, private val cipher: SecretCipher? = null) {
    data class Change(val extensionId: String, val trackId: String, val favourite: Boolean)

    private class Source(val file: SavedItems, val tracks: MutableStateFlow<List<Track>>)

    private val sources = HashMap<String, Source>()
    private val changed = MutableSharedFlow<Change>(extraBufferCapacity = 64)

    /** Every favourite added or removed, for what shows the state of one track. */
    val changes: SharedFlow<Change> = changed.asSharedFlow()

    /** The favourites of [extensionId], followed as they change. Throws if they cannot be read for now. */
    fun of(extensionId: String): StateFlow<List<Track>> = source(extensionId).tracks

    fun contains(extensionId: String, trackId: String): Boolean = of(extensionId).value.any { it.id == trackId }

    /** On disk when this returns; throws, and changes nothing, if it cannot be saved. */
    @Synchronized
    fun set(extensionId: String, track: Track, favourite: Boolean) {
        val source = source(extensionId)
        source.file.set(track, favourite)
        source.tracks.value = source.file.all().filterIsInstance<Track>()
        changed.tryEmit(Change(extensionId, track.id, favourite))
    }

    @Synchronized
    private fun source(extensionId: String): Source = sources.getOrPut(extensionId) {
        val file = SavedItems(File(dir, fileName(extensionId)), cipher) { it.id }
        Source(file, MutableStateFlow(file.all().filterIsInstance<Track>()))
    }

    /** The id is written by the extension: only safe characters are kept, and a digest tells apart those that end up alike. */
    private fun fileName(extensionId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(extensionId.encodeToByteArray()).take(4).joinToString("") { "%02x".format(it) }
        return extensionId.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }.take(40) + "-$digest.json"
    }
}
