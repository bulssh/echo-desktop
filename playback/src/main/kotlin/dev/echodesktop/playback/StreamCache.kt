package dev.echodesktop.playback

import dev.echodesktop.core.util.AtomicFiles
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Streams already played, kept on disk so that playing them again needs no download (Android's
 * player cache). One folder per stream, cut into pieces of [PIECE] bytes: a stream heard in part, or
 * out of order after seeking, keeps what it has. The streams used longest ago leave first.
 */
class StreamCache(private val dir: File, private val maxBytes: () -> Long) {
    private val log = LoggerFactory.getLogger(StreamCache::class.java)

    data class Info(val total: Long, val type: String?)

    /** A stream too large for the cache would push out everything else. */
    fun accepts(total: Long): Boolean = total > 0 && total <= maxBytes() / 2

    val isEnabled: Boolean get() = maxBytes() > 0

    fun usedBytes(): Long = dir.listFiles().orEmpty().sumOf { it.listFiles().orEmpty().sumOf(File::length) }

    @Synchronized
    fun clear() {
        dir.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun entry(key: String): Entry =
        Entry(File(dir, MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }))

    /** Removes the streams used longest ago, except [kept], until the size chosen in the settings is respected. */
    @Synchronized
    fun trim(kept: Entry? = null) {
        val entries = dir.listFiles().orEmpty().filter { it.isDirectory }.map { it to it.listFiles().orEmpty().sumOf(File::length) }
        var used = entries.sumOf { it.second }
        for ((folder, size) in entries.sortedBy { File(it.first, INFO).lastModified() }) {
            if (used <= maxBytes()) return
            if (folder != kept?.folder && folder.deleteRecursively()) used -= size
        }
    }

    inner class Entry internal constructor(internal val folder: File) {
        /** Null when nothing is known of this stream yet. */
        fun info(): Info? = runCatching {
            val file = File(folder, INFO)
            val lines = AtomicFiles.readOrNull(file)?.decodeToString()?.lines() ?: return null
            file.setLastModified(System.currentTimeMillis())
            Info(lines[0].toLong(), lines.getOrNull(1)?.takeIf { it.isNotEmpty() })
        }.getOrNull()

        fun has(index: Long, info: Info): Boolean = piece(index).length() == sizeOf(index, info)

        fun read(index: Long, info: Info): ByteArray? =
            if (has(index, info)) runCatching { piece(index).readBytes() }.getOrNull()?.takeIf { it.size.toLong() == sizeOf(index, info) } else null

        /** Keeping a piece is a bonus: a full or read-only disk must not stop the music. */
        fun write(index: Long, bytes: ByteArray, info: Info) = synchronized(this@StreamCache) {
            try {
                val known = File(folder, INFO)
                if (!known.isFile) AtomicFiles.write(known, "${info.total}\n${info.type.orEmpty()}".encodeToByteArray())
                AtomicFiles.write(piece(index), bytes)
            } catch (e: IOException) {
                log.debug("Cannot keep a piece of the stream: {}", e.message)
            }
        }

        fun delete() = synchronized(this@StreamCache) { folder.deleteRecursively() }

        private fun piece(index: Long) = File(folder, index.toString())
    }

    companion object {
        const val PIECE = 1024 * 1024L
        private const val INFO = "info"

        /** Length of a piece: only the last one is shorter. */
        fun sizeOf(index: Long, info: Info): Long = minOf(PIECE, info.total - index * PIECE)
    }
}
