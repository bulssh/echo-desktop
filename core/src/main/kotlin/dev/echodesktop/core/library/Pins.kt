package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.echodesktop.core.security.SecretCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Something kept in front on the home page, with the source it comes from. */
@Serializable
data class Pin(val extensionId: String, val item: EchoMediaItem) {
    /** Two kinds of items can have the same id in a source. */
    val key: String get() = "${item::class.simpleName}:$extensionId:${item.id}"
}

/**
 * What was pinned to the home page, from every source together, the latest first.
 *
 * The first call reads the file: not to be made from the interface's thread.
 */
class Pins(file: File, cipher: SecretCipher? = null) {
    private val file = BackedUpFile(file, ListSerializer(Pin.serializer()), cipher)
    private val pins by lazy { MutableStateFlow(this.file.read().orEmpty()) }

    /** Followed as they change. Throws if they cannot be read for now. */
    fun all(): StateFlow<List<Pin>> = pins.asStateFlow()

    fun contains(extensionId: String, item: EchoMediaItem): Boolean = Pin(extensionId, item).key.let { key -> pins.value.any { it.key == key } }

    /** On disk when this returns; throws, and changes nothing, if it cannot be saved. */
    @Synchronized
    fun set(extensionId: String, item: EchoMediaItem, pinned: Boolean) {
        if (contains(extensionId, item) == pinned) return
        val pin = Pin(extensionId, item)
        val after = if (pinned) listOf(pin) + pins.value else pins.value.filter { it.key != pin.key }
        file.write(after)
        pins.value = after
    }

    /** [item] as it is now, after a change of its name or picture; nothing if it is not pinned. */
    @Synchronized
    fun update(extensionId: String, item: EchoMediaItem) {
        val pin = Pin(extensionId, item)
        val after = pins.value.map { if (it.key == pin.key && (it.item.title != item.title || it.item.cover != item.cover)) pin else it }
        if (after == pins.value) return
        file.write(after)
        pins.value = after
    }
}
