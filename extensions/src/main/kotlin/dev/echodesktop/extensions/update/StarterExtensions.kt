package dev.echodesktop.extensions.update

import dev.echodesktop.core.AppConfig.StarterExtension
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.extensions.FileExtensionSource
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.eapk.InvalidExtensionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Installs the extensions listed in `app.json` from the releases of their authors: Echo ships none of them.
 *
 * Each one is handled once, and [handled] remembers it: an extension that was removed later does not
 * come back, and one that is already installed is left as it is.
 */
class StarterExtensions(
    private val wanted: List<StarterExtension>,
    private val updater: ExtensionUpdater,
    private val installed: FileExtensionSource,
    private val handled: KeyValueStore,
    private val temporary: File,
) {
    private val log = LoggerFactory.getLogger(StarterExtensions::class.java)

    /** What one pass did; [missing] are to be tried again later (no network, server refusal…). */
    data class Outcome(val added: List<String>, val missing: List<String>)

    /** Installs what was never handled. The installed extensions must have been read before. */
    suspend fun installMissing(): Outcome {
        val present = installed.extensions.value.orEmpty().mapNotNull { it.getOrNull()?.first?.id }.toSet()
        val added = mutableListOf<String>()
        val missing = mutableListOf<String>()
        for (extension in wanted) {
            if (handled.getBoolean(extension.id) == true) continue
            if (extension.id in present || installed.isInstalled(extension.id)) {
                handled.putBoolean(extension.id, true)
                continue
            }
            try {
                install(extension)
                handled.putBoolean(extension.id, true)
                added += extension.name
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("{} is not installed yet: {}", extension.name, e.message ?: e.javaClass.simpleName)
                missing += extension.name
            }
        }
        return Outcome(added, missing)
    }

    private suspend fun find(extension: StarterExtension): RemoteExtension = try {
        updater.latest(extension.url) ?: throw IOException("no .eapk file in the latest release")
    } catch (e: IOException) {
        extension.file?.let(updater::directLink) ?: throw e
    }

    private suspend fun install(extension: StarterExtension) {
        val remote = find(extension)
        val file = File(temporary, "ext-download-${UUID.randomUUID()}.eapk")
        try {
            updater.download(remote, file)
            val id = withContext(Dispatchers.IO) { EapkFile.open(file).manifest.id }
            if (id != extension.id) throw InvalidExtensionException("the file is the extension '$id', not '${extension.id}'")
            // Added by hand while it was being downloaded: that one stays.
            if (!installed.isInstalled(id)) installed.install(file)
        } finally {
            file.delete()
        }
    }
}
