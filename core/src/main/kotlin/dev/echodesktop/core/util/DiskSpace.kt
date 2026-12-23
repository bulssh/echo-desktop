package dev.echodesktop.core.util

import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Refuses to start writing a large file on an almost full disk, with a message that says so. */
object DiskSpace {
    /** Left free for Windows and for the saved state of the application. */
    const val RESERVE_BYTES = 200L * 1024 * 1024

    /** Free bytes on the disk of [path] (which may not exist yet), or null when unknown. */
    fun free(path: File): Long? {
        val existing = generateSequence(path.absoluteFile) { it.parentFile }.firstOrNull { it.exists() } ?: return null
        return try {
            Files.getFileStore(existing.toPath()).usableSpace
        } catch (_: IOException) {
            null
        }
    }

    /** Throws [DiskFullException] unless [needed] bytes (0 when unknown) fit on the disk of [path]. */
    fun require(path: File, needed: Long = 0, free: Long? = free(path)) {
        if (free != null && free < needed.coerceAtLeast(0) + RESERVE_BYTES) throw DiskFullException(free)
    }
}

class DiskFullException(free: Long) :
    IOException("Not enough free space on the disk (${free / (1024 * 1024)} MB left). Free some space, then retry the download.")
