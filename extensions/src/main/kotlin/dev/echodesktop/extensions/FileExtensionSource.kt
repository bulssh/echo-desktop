package dev.echodesktop.extensions

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.extensions.ExtensionEntry
import dev.echodesktop.core.extensions.ExtensionSource
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.eapk.InvalidExtensionException
import dev.echodesktop.extensions.loader.ExtensionClassLoader
import dev.echodesktop.extensions.loader.ExtensionFolders
import dev.echodesktop.extensions.loader.ExtensionInstantiator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Extensions installed as `.eapk` files in [AppPaths.extensions].
 *
 * Parsing is cached by file content (SHA-256), and the extension code is only
 * converted and instantiated the first time it is used.
 */
class FileExtensionSource(private val paths: AppPaths) : ExtensionSource {
    private val log = LoggerFactory.getLogger(FileExtensionSource::class.java)
    private val instantiator = ExtensionInstantiator(paths.extensionCode)
    private val mutex = Mutex()
    private val cache = HashMap<String, Pair<String, Result<ExtensionEntry>>>()
    private val loaders = HashMap<String, ExtensionClassLoader>()
    private val state = MutableStateFlow<List<Result<ExtensionEntry>>?>(null)

    override val extensions: StateFlow<List<Result<ExtensionEntry>>?> = state

    override suspend fun refresh() = withContext(Dispatchers.IO) {
        mutex.withLock {
            paths.extensions.mkdirs()
            val files = paths.extensions.listFiles { f -> f.isFile && f.extension.equals("eapk", true) }.orEmpty()
            val next = files.associate { file ->
                val sha = runCatching { EapkFile.sha256(file) }.getOrDefault("")
                val previous = cache[file.absolutePath]
                file.absolutePath to (if (previous != null && previous.first == sha) previous else sha to parse(file))
            }
            // Close class loaders of removed or replaced extensions.
            cache.filterKeys { it !in next || next[it]?.first != cache[it]?.first }.keys.forEach { path ->
                loaders.remove(path)?.close()
            }
            cache.clear()
            cache.putAll(next)
            state.value = next.values.map { it.second }
        }
    }

    private fun parse(file: File): Result<ExtensionEntry> = runCatching {
        val eapk = EapkFile.open(file)
        val m = eapk.manifest
        val metadata = Metadata(
            className = m.className,
            path = file.absolutePath,
            importType = ImportType.File,
            type = m.type,
            id = m.id,
            name = m.name,
            version = m.version,
            description = m.description,
            author = m.author,
            authorUrl = m.authorUrl,
            icon = m.iconUrl?.toImageHolder(),
            repoUrl = m.repoUrl,
            updateUrl = m.updateUrl,
            preservedPackages = m.preservedPackages,
            isEnabled = m.enabledByDefault,
        )
        metadata to lazy { instantiate(eapk) }
    }.onFailure { log.warn("Cannot load extension file {}", file.name, it) }
        .recoverCatching { throw InvalidExtensionException("${file.name}: ${it.message}", it) }

    private fun instantiate(eapk: EapkFile): ExtensionClient {
        val start = System.nanoTime()
        val id = eapk.manifest.id
        val folders = ExtensionFolders(
            files = File(paths.extensionData, "$id/files"),
            cache = File(paths.cache, "extensions/$id"),
            externalStorage = paths.musicFolder,
        )
        val (client, loader) = instantiator.instantiate(eapk, folders)
        synchronized(loaders) { loaders[eapk.file.absolutePath] = loader }
        log.info("Loaded extension {} {} ({})", id, eapk.manifest.version, eapk.manifest.type)
        Telemetry.event("extension.loaded") {
            this["extension"] = id
            this["version"] = eapk.manifest.version
            this["file"] = eapk.file.absolutePath
            this["size_bytes"] = eapk.file.length()
            this["sha256"] = EapkFile.sha256(eapk.file)
            durationMs = (System.nanoTime() - start) / 1_000_000
        }
        return client
    }

    /**
     * Validates [source] and installs it. Returns the parsed archive so the caller can show
     * the extension name and checksum. An existing extension with the same id is replaced.
     */
    suspend fun install(source: File): EapkFile = withContext(Dispatchers.IO) {
        val eapk = EapkFile.open(source)
        val target = File(paths.extensions, "${eapk.manifest.id}.eapk")
        val previous = if (Telemetry.backend == null || !target.isFile) null else runCatching { EapkFile.open(target).manifest.version }.getOrNull()
        mutex.withLock {
            loaders.remove(target.absolutePath)?.close()
            // Streamed copy (extensions can be large), then atomic replace.
            paths.extensions.mkdirs()
            val temp = File.createTempFile("install-", ".tmp", paths.extensions)
            try {
                source.inputStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
                java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } finally {
                temp.delete()
            }
        }
        refresh()
        Telemetry.event("extension.installed") {
            this["extension"] = eapk.manifest.id
            this["version"] = eapk.manifest.version
            this["previous_version"] = previous
            this["file"] = source.absolutePath
        }
        EapkFile.open(target)
    }

    fun isInstalled(id: String) = File(paths.extensions, "$id.eapk").isFile

    /** Removes the extension file and, if [deleteData], its private data and cache. */
    suspend fun uninstall(id: String, deleteData: Boolean) = withContext(Dispatchers.IO) {
        require(id.matches(Regex("^[A-Za-z0-9._-]{1,64}$"))) { "invalid id" }
        mutex.withLock {
            val target = File(paths.extensions, "$id.eapk")
            loaders.remove(target.absolutePath)?.close()
            target.delete()
            paths.extensionCode.listFiles { f -> f.name.startsWith("$id-") }?.forEach { it.deleteRecursively() }
            if (deleteData) {
                File(paths.extensionData, id).deleteRecursively()
                File(paths.cache, "extensions/$id").deleteRecursively()
            }
        }
        Telemetry.event("extension.uninstalled") { this["extension"] = id; this["delete_data"] = deleteData }
        refresh()
    }
}
