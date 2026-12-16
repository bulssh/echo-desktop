package dev.echodesktop.core.playback

import dev.echodesktop.core.util.AtomicFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File

/** One listened track: what played, from which source, and when (epoch ms). */
@Serializable
data class HistoryEntry(val item: QueueItem, val playedAt: Long)

/**
 * Listening history, newest first, capped at [max] entries and saved next to the queue.
 * A track played again moves to the top instead of being listed twice in a row.
 */
class PlayHistory(private val file: File, private val max: Int = 300) {
    private val log = LoggerFactory.getLogger(PlayHistory::class.java)
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(HistoryEntry.serializer())
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<HistoryEntry>> = _items

    private fun load(): List<HistoryEntry> = runCatching {
        AtomicFiles.readOrNull(file)?.let { json.decodeFromString(serializer, it.decodeToString()) }.orEmpty()
    }.getOrElse { log.warn("Listening history is unreadable, starting a new one", it); emptyList() }

    @Synchronized
    fun add(item: QueueItem, at: Long) {
        val previous = _items.value
        val withoutRepeat = if (previous.firstOrNull()?.let { it.item.track.id == item.track.id && it.item.extensionId == item.extensionId } == true) {
            previous.drop(1)
        } else previous
        val list = (listOf(HistoryEntry(item, at)) + withoutRepeat).take(max)
        _items.value = list
        save(list)
    }

    @Synchronized
    fun clear() {
        _items.value = emptyList()
        save(emptyList())
    }

    private fun save(list: List<HistoryEntry>) {
        runCatching { AtomicFiles.write(file, json.encodeToString(serializer, list).encodeToByteArray()) }
            .onFailure { log.warn("Cannot save the listening history", it) }
    }
}
