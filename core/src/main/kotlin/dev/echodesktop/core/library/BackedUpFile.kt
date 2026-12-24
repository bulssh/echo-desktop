package dev.echodesktop.core.library

import dev.echodesktop.core.security.SealedFiles
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.core.util.AtomicFiles
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException

/**
 * A JSON file that must not be lost. An interrupted write leaves the previous version in place.
 * The version before the last change is also kept (`*.bak`) and used if the file turns out to be
 * damaged; a damaged file is set aside (`*.corrupt`), never deleted.
 */
internal class BackedUpFile<T : Any>(
    private val file: File,
    private val serializer: KSerializer<T>,
    private val cipher: SecretCipher?,
) {
    private val backup = File(file.path + BACKUP)

    /** On disk when this returns; throws if it cannot be saved. */
    fun write(value: T) {
        // The backup is written the same safe way; without it the change itself is still saved.
        runCatching { AtomicFiles.readOrNull(file)?.let { AtomicFiles.write(backup, it) } }
            .onFailure { log.warn("Cannot keep the previous version of {}", file.name, it) }
        SealedFiles.write(file, json.encodeToString(serializer, value).encodeToByteArray(), cipher)
    }

    /**
     * Null if there is no file, or nothing readable in it. Throws if it cannot be read for now
     * (locked, disk error): carrying on without it could overwrite it.
     */
    fun read(): T? {
        decode(file)?.let { return it }
        val previous = decode(backup)
        if (file.exists()) {
            val aside = File(file.parentFile, "${file.nameWithoutExtension}.${System.currentTimeMillis()}.corrupt")
            if (!file.renameTo(aside)) throw IOException("Cannot set the damaged file ${file.name} aside")
            log.error("{} is damaged, kept as {}; previous version {}", file.name, aside.name, if (previous != null) "restored" else "not available")
        }
        if (previous != null) AtomicFiles.readOrNull(backup)?.let { AtomicFiles.write(file, it) }
        return previous
    }

    fun delete() {
        // The backup goes first: alone, it would bring the content back at the next start.
        for (f in listOf(backup, file)) if (!f.delete() && f.exists()) throw IOException("Cannot delete ${f.name}")
    }

    /** The content of [source], or null if it is missing or damaged. */
    private fun decode(source: File): T? = try {
        SealedFiles.readOrNull(source, cipher)?.let { json.decodeFromString(serializer, it.decodeToString()) }
    } catch (e: IllegalArgumentException) { // Not JSON, or not the expected content.
        log.error("Cannot decode {}: {}", source.name, e.javaClass.simpleName)
        null
    } catch (e: java.security.GeneralSecurityException) {
        log.error("Cannot decrypt {}: {}", source.name, e.javaClass.simpleName)
        null
    }

    companion object {
        const val BACKUP = ".bak"
        private val log = LoggerFactory.getLogger(BackedUpFile::class.java)
        private val json = Json { ignoreUnknownKeys = true }
    }
}
