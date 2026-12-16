package dev.echodesktop.core.util

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Crash-safe file writes: data goes to a temporary file which then replaces the target. */
object AtomicFiles {
    @Throws(IOException::class)
    fun write(target: File, bytes: ByteArray) = write(target) { it.write(bytes) }

    /**
     * Writes with [writer]. If anything fails (disk full, folder not writable...) the previous
     * content of [target] is kept and the temporary file is removed.
     */
    @Throws(IOException::class)
    fun write(target: File, writer: (java.io.OutputStream) -> Unit) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.tmp")
        try {
            java.io.FileOutputStream(tmp).use { out ->
                writer(out)
                out.flush()
                out.fd.sync()
            }
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** Reads [file], or returns null if it does not exist. A leftover temp file is ignored. */
    fun readOrNull(file: File): ByteArray? = if (file.isFile) file.readBytes() else null
}
