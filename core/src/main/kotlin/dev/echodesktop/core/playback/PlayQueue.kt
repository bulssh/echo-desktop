package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.random.Random

/**
 * [All] loops the whole queue. [One] plays the current track once more, then goes back to [Off].
 * The names are stored in the saved queue: do not rename them.
 */
@Serializable
enum class RepeatMode {
    Off, All, One;

    /** Mode the repeat button switches to. */
    fun toggled(): RepeatMode = when (this) { Off -> All; All -> One; One -> Off }
}

/** One entry of the play queue. [uid] distinguishes duplicates of the same track. */
@Serializable
data class QueueItem(
    val extensionId: String,
    val track: Track,
    val context: EchoMediaItem? = null,
    val uid: String = UUID.randomUUID().toString(),
)

/** Serializable state of the queue, used for persistence. */
@Serializable
data class QueueSnapshot(
    val items: List<QueueItem> = emptyList(),
    val original: List<QueueItem>? = null,
    val index: Int = -1,
    val repeat: RepeatMode = RepeatMode.Off,
    val positionMs: Long = 0,
    /** Uids of the items added with "play next". */
    val next: Set<String> = emptySet(),
)

/**
 * Play queue with shuffle (the original order is kept so turning shuffle off restores it)
 * and repeat modes. Pure logic, not thread-safe: callers serialize access.
 */
class PlayQueue(private val random: Random = Random.Default) {
    var items: List<QueueItem> = emptyList()
        private set
    private var original: List<QueueItem>? = null
    var index: Int = -1
        private set
    var repeat: RepeatMode = RepeatMode.Off

    /** Uids of the items added with "play next": those that directly follow the current one are played in the order they were added. */
    private var next: Set<String> = emptySet()

    val isShuffled: Boolean get() = original != null
    val current: QueueItem? get() = items.getOrNull(index)

    fun set(newItems: List<QueueItem>, startIndex: Int = 0, shuffle: Boolean = false) {
        items = newItems
        original = null
        next = emptySet()
        index = if (newItems.isEmpty()) -1 else startIndex.coerceIn(0, newItems.lastIndex)
        if (shuffle) setShuffle(true)
    }

    /** Plays [newItems] after the current item and after those added this way before them. */
    fun addNext(newItems: List<QueueItem>) {
        val at = if (index < 0) items.size else index + 1 + items.drop(index + 1).takeWhile { it.uid in next }.size
        next = next + newItems.map { it.uid }
        items = items.take(at) + newItems + items.drop(at)
        original = original?.let { it + newItems }
        if (index < 0 && items.isNotEmpty()) index = 0
    }

    fun addLast(newItems: List<QueueItem>) {
        items = items + newItems
        original = original?.let { it + newItems }
        if (index < 0 && items.isNotEmpty()) index = 0
    }

    /** Replaces everything after the current item (TrackMix). Shuffle is turned off. */
    fun replaceUpcoming(newItems: List<QueueItem>) {
        original = null
        next = emptySet()
        items = (if (index >= 0) items.take(index + 1) else emptyList()) + newItems
        if (index < 0 && items.isNotEmpty()) index = 0
    }

    fun remove(position: Int) {
        if (position !in items.indices) return
        val removed = items[position]
        items = items.filterIndexed { i, _ -> i != position }
        original = original?.filter { it.uid != removed.uid }
        next = next - removed.uid
        index = when {
            items.isEmpty() -> -1
            position < index -> index - 1
            position == index -> index.coerceAtMost(items.lastIndex)
            else -> index
        }
    }

    fun move(from: Int, to: Int) {
        if (from !in items.indices || to !in items.indices || from == to) return
        val list = items.toMutableList()
        val item = list.removeAt(from)
        list.add(to, item)
        val currentUid = current?.uid
        items = list
        index = items.indexOfFirst { it.uid == currentUid }
        // Dropped among those to play next, it is one of them; away from them, it no longer is.
        if (items.getOrNull(to + 1)?.uid in next) next = next + item.uid
        else if (to - 1 != index && items.getOrNull(to - 1)?.uid !in next) next = next - item.uid
    }

    /** Takes the place of the item that has the same uid, wherever it is. */
    fun replace(item: QueueItem) {
        items = items.map { if (it.uid == item.uid) item else it }
        original = original?.map { if (it.uid == item.uid) item else it }
    }

    fun clear() = set(emptyList())

    fun jumpTo(position: Int): Boolean {
        if (position !in items.indices) return false
        index = position
        return true
    }

    /**
     * Index to play when the current item finished on its own, or null at the end of the queue.
     * Uses up [RepeatMode.One]: the item is replayed a single time.
     */
    fun takeNextAfterEnd(): Int? {
        if (items.isEmpty() || repeat != RepeatMode.One) return nextIndex()
        repeat = RepeatMode.Off
        return index
    }

    /** Index of the item after the current one, or null at the end of the queue. */
    fun nextIndex(): Int? = when {
        items.isEmpty() -> null
        index < items.lastIndex -> index + 1
        repeat == RepeatMode.All -> 0
        else -> null
    }

    fun previousIndex(): Int? = when {
        items.isEmpty() -> null
        index > 0 -> index - 1
        repeat == RepeatMode.All -> items.lastIndex
        else -> null
    }

    fun setShuffle(enabled: Boolean) {
        if (enabled == isShuffled) return
        val cur = current
        if (enabled) {
            original = items
            val head = if (index >= 0) items.take(index + 1) else emptyList()
            val tail = items.drop(index + 1).shuffled(random)
            // The current item goes first so playback continues seamlessly.
            items = listOfNotNull(cur) + (head - setOfNotNull(cur)).shuffled(random) + tail
            index = if (cur == null) -1 else 0
        } else {
            val restored = original ?: items
            original = null
            items = restored.filter { o -> items.any { it.uid == o.uid } }
            index = items.indexOfFirst { it.uid == cur?.uid }
        }
    }

    fun snapshot(positionMs: Long) = QueueSnapshot(items, original, index, repeat, positionMs, next)

    fun restore(snapshot: QueueSnapshot) {
        items = snapshot.items
        original = snapshot.original
        index = if (items.isEmpty()) -1 else snapshot.index.coerceIn(0, items.lastIndex)
        repeat = snapshot.repeat
        next = snapshot.next
    }
}
