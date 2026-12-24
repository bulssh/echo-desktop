package dev.echodesktop.core.library

import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.util.UUID

/** A playlist kept on this computer. Tracks are stored whole, so they stay listed when their source is away. */
@Serializable
data class StoredPlaylist(
    val id: String,
    val title: String,
    val description: String? = null,
    /** Name of the cover picture in the store's folder. */
    val cover: String? = null,
    /** Epoch milliseconds. */
    val created: Long = 0,
    val tracks: List<Track> = emptyList(),
    /** What the playlist was made from by Echo (a downloaded album…); null for a playlist of the user. */
    val origin: String? = null,
    /** Picture of [origin], used without a [cover]. */
    val image: ImageHolder? = null,
)

/**
 * Playlists and liked tracks saved in [dir], one file per playlist.
 *
 * Every change is on disk before the call returns, and a damaged or interrupted write falls back
 * to the version before it (see [BackedUpFile]).
 * A change that cannot be saved (disk full…) throws and leaves the playlist as it was.
 *
 * [key] tells tracks apart: two tracks with the same key are the same track.
 */
class PlaylistStore(
    private val dir: File,
    private val cipher: SecretCipher? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val key: (Track) -> String = { it.id },
) {
    private var loaded: LinkedHashMap<String, StoredPlaylist>? = null
    private var likedKeys: Pair<StoredPlaylist, Set<String>>? = null

    /** Every playlist: the liked tracks first (even when empty), then the oldest playlist to the newest. */
    @Synchronized
    fun all(): List<StoredPlaylist> {
        val map = playlists()
        return listOf(liked()) + map.values.filter { it.id != LIKED }.sortedBy { it.created }
    }

    /** The playlist [id], or null if there is none (deleted since). */
    @Synchronized
    fun find(id: String): StoredPlaylist? = if (id == LIKED) liked() else playlists()[id]

    private fun liked() = playlists()[LIKED] ?: StoredPlaylist(LIKED, "Liked")

    @Synchronized
    fun create(title: String, description: String?): StoredPlaylist {
        return save(StoredPlaylist(UUID.randomUUID().toString(), title, description, created = nextDate()))
    }

    /** Strictly increasing, so the order stays the same even if the clock goes back. */
    private fun nextDate() = maxOf(now(), (playlists().values.maxOfOrNull { it.created } ?: 0) + 1)

    @Synchronized
    fun edit(id: String, title: String, description: String?): StoredPlaylist {
        require(id != LIKED) { "The liked tracks cannot be renamed" }
        return save(get(id).copy(title = title, description = description))
    }

    /** Copies [picture] into the store as the cover of the playlist; null removes the cover. */
    @Synchronized
    fun setCover(id: String, picture: File?): StoredPlaylist {
        val before = get(id)
        // A new name each time: pictures are cached by address.
        val name = picture?.let { "$id-${UUID.randomUUID()}.${it.extension.ifEmpty { "jpg" }}" }
        if (picture != null && name != null) AtomicFiles.write(File(dir, name)) { out -> picture.inputStream().use { it.copyTo(out) } }
        val after = save(before.copy(cover = name))
        before.cover?.let { File(dir, it).delete() }
        return after
    }

    fun coverFile(playlist: StoredPlaylist): File? = playlist.cover?.let { File(dir, it) }?.takeIf { it.isFile }

    @Synchronized
    fun delete(id: String) {
        require(id != LIKED) { "The liked tracks cannot be deleted" }
        val playlist = playlists()[id] ?: return
        file(id).delete()
        playlists().remove(id)
        playlist.cover?.let { File(dir, it).delete() }
    }

    /** Inserts [new] at [index]. The liked tracks never hold the same track twice. */
    @Synchronized
    fun add(id: String, index: Int, new: List<Track>): StoredPlaylist {
        val before = get(id)
        val fresh = if (id != LIKED) new else {
            val known = before.tracks.mapTo(HashSet(), key)
            new.filter { known.add(key(it)) }
        }
        if (fresh.isEmpty()) return before
        val tracks = before.tracks.toMutableList().apply { addAll(index.coerceIn(0, size), fresh) }
        return save(before.copy(tracks = tracks))
    }

    /**
     * Adds [track] to the playlist made from [origin], created if needed with [model]'s details.
     * [order] is the place of a track in the origin: tracks arrive in any order and end up sorted,
     * without undoing what the user moved or added.
     */
    @Synchronized
    fun collect(origin: String, model: StoredPlaylist, track: Track, order: (Track) -> Int?): StoredPlaylist {
        val before = playlists().values.find { it.origin == origin } ?: model.copy(
            id = UUID.randomUUID().toString(), created = nextDate(), tracks = emptyList(), origin = origin,
        )
        if (contains(before, track)) return before
        val own = order(track)
        val index = own?.let { before.tracks.indexOfFirst { other -> order(other)?.let { it > own } == true } }?.takeIf { it >= 0 }
        return save(before.copy(tracks = before.tracks.toMutableList().apply { add(index ?: size, track) }))
    }

    /** Removes the tracks at [indexes] of [shown], the list the caller was looking at. */
    @Synchronized
    fun remove(id: String, shown: List<Track>, indexes: List<Int>): StoredPlaylist {
        val before = get(id)
        val positions = indexes.toSet().mapTo(HashSet()) { position(before, shown, it) }
        return save(before.copy(tracks = before.tracks.filterIndexed { i, _ -> i !in positions }))
    }

    /** Moves the track at [from] of [shown], the list the caller was looking at, to [to]. */
    @Synchronized
    fun move(id: String, shown: List<Track>, from: Int, to: Int): StoredPlaylist {
        val before = get(id)
        val tracks = before.tracks.toMutableList()
        val track = tracks.removeAt(position(before, shown, from))
        tracks.add(to.coerceIn(0, tracks.size), track)
        return save(before.copy(tracks = tracks))
    }

    /** Where the track at [index] of [shown] is now; refuses to touch another track if the list has changed. */
    private fun position(playlist: StoredPlaylist, shown: List<Track>, index: Int): Int {
        val wanted = shown.getOrNull(index)?.let(key)
        if (wanted != null) {
            if (playlist.tracks.getOrNull(index)?.let(key) == wanted) return index
            val moved = playlist.tracks.indices.filter { key(playlist.tracks[it]) == wanted }
            if (moved.size == 1) return moved.single()
        }
        throw IllegalStateException("The playlist has changed, open it again")
    }

    @Synchronized
    fun setLiked(track: Track, liked: Boolean) {
        if (liked) {
            add(LIKED, 0, listOf(track)) // The latest first, as on Android.
        } else if (isLiked(track)) {
            val before = liked()
            save(before.copy(tracks = before.tracks.filter { key(it) != key(track) }))
        }
    }

    /** Whether [track] is in [playlist]. */
    fun contains(playlist: StoredPlaylist, track: Track): Boolean = key(track).let { wanted -> playlist.tracks.any { key(it) == wanted } }

    @Synchronized
    fun isLiked(track: Track): Boolean {
        val playlist = liked()
        val known = likedKeys?.takeIf { it.first === playlist }?.second
            ?: playlist.tracks.mapTo(HashSet(), key).also { likedKeys = playlist to it }
        return key(track) in known
    }

    /** Replaces the tracks for which [replacement] gives another one (a file that was moved). */
    @Synchronized
    fun replaceTracks(replacement: (Track) -> Track?) {
        playlists().values.toList().forEach { playlist ->
            var changed = false
            val tracks = playlist.tracks.map { track -> replacement(track)?.also { changed = true } ?: track }
            if (changed) save(playlist.copy(tracks = if (playlist.id == LIKED) tracks.distinctBy(key) else tracks))
        }
    }

    private fun get(id: String) = find(id) ?: throw NoSuchElementException("This playlist no longer exists")

    private fun save(playlist: StoredPlaylist): StoredPlaylist {
        val map = playlists()
        val stored = if (playlist.created == 0L) playlist.copy(created = now()) else playlist
        file(stored.id).write(stored)
        map[stored.id] = stored
        return stored
    }

    /**
     * Read at first use. A file that cannot be read for now (locked, disk error) makes the call
     * fail, and it is tried again at the next one: carrying on without it could overwrite it.
     */
    private fun playlists(): LinkedHashMap<String, StoredPlaylist> {
        loaded?.let { return it }
        if (dir.exists() && !dir.isDirectory) throw IOException("The playlists folder is not a folder")
        val names = if (dir.exists()) dir.list() ?: throw IOException("Cannot read the playlists folder") else emptyArray()
        val ids = names.mapNotNull { name -> SUFFIXES.firstOrNull(name::endsWith)?.let(name::removeSuffix) }.toSortedSet()
        val map = LinkedHashMap<String, StoredPlaylist>()
        ids.forEach { id -> file(id).read()?.let { map[id] = it.copy(id = id) } }
        loaded = map
        return map
    }

    private fun file(id: String) = BackedUpFile(File(dir, id + SUFFIX), StoredPlaylist.serializer(), cipher)

    companion object {
        /** Id of the playlist of liked tracks: always there, cannot be renamed or deleted. */
        const val LIKED = "liked"
        private const val SUFFIX = ".json"
        private val SUFFIXES = listOf(SUFFIX + BackedUpFile.BACKUP, SUFFIX)
    }
}
