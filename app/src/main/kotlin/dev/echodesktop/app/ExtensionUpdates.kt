package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Message
import dev.echodesktop.extensions.update.ExtensionUpdater
import dev.echodesktop.extensions.update.RemoteExtension
import dev.echodesktop.extensions.update.StarterExtensions
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.platform.deviceAbis
import dev.echodesktop.extensions.eapk.EapkFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.io.File
import dev.echodesktop.core.AppEvents.Subject
import java.util.UUID

/** Checks installed extensions for updates and installs extensions from links. */
class ExtensionUpdates(private val container: AppContainer) {
    private val log = LoggerFactory.getLogger(ExtensionUpdates::class.java)
    private val updater = ExtensionUpdater(container.http, maxSize = container.config.updates.maxExtensionSizeMb * 1024L * 1024L, abis = deviceAbis())
    private val lock = Mutex()
    private val _available = MutableStateFlow<Map<String, RemoteExtension>>(emptyMap())
    val available: StateFlow<Map<String, RemoteExtension>> = _available
    val checking = MutableStateFlow(false)

    val autoCheck: Boolean get() = container.settings.app.getBoolean(KEY_AUTO) ?: true

    fun startAutoCheck() = container.scope.launch {
        delay(15_000)
        while (true) {
            if (autoCheck) runCatching { checkAll(quiet = true) }.onFailure { log.info("Update check failed: {}", it.message) }
            delay(container.config.updates.checkIntervalHours * 60 * 60 * 1000L)
        }
    }

    /** Adds the usual extensions at the first launch, trying again until each could be fetched once. */
    fun installStarters() = container.scope.launch {
        val starters = StarterExtensions(
            container.config.starterExtensions, updater, container.fileExtensions,
            KeyValueStore(File(container.paths.settings, "starter-extensions.json")), container.paths.cache,
        )
        delay(FIRST_INSTALL_DELAY)
        var wait = 30_000L
        while (true) {
            val outcome = lock.withLock { starters.installMissing() }
            if (outcome.added.isNotEmpty()) container.events.tell(Message("${tr("Installed")}: ${outcome.added.joinToString()}"), Subject.Extensions)
            if (outcome.missing.isEmpty()) break
            delay(wait)
            wait = (wait * 2).coerceAtMost(MAX_RETRY_DELAY)
        }
    }

    suspend fun checkAll(quiet: Boolean = false) = lock.withLock {
        checking.value = true
        try {
            val found = mutableMapOf<String, RemoteExtension>()
            container.extensions.all.value.filter { it.metadata.importType == ImportType.File }.forEach { ext ->
                val url = ext.metadata.updateUrl ?: return@forEach
                runCatching { updater.findUpdate(url, ext.metadata.version) }
                    .onSuccess { r -> if (r != null) found[ext.id] = r }
                    .onFailure { if (!quiet) container.events.fail(IllegalStateException("${ext.name}: ${it.message}", it), Subject.OneExtension(ext.type, ext.id)) }
            }
            _available.value = found
            if (found.isNotEmpty()) container.events.tell(Message("Extension updates available: ${found.size}"), Subject.Extensions)
            else if (!quiet) container.events.messages.emit(Message("Extensions are up to date"))
        } finally {
            checking.value = false
        }
    }

    suspend fun update(id: String) {
        val remote = _available.value[id] ?: return
        installRemote(remote)
        _available.value = _available.value - id
    }

    /** Installs from a GitHub repository, a releases API URL or a direct `.eapk` link. False when [confirm] refuses the file. */
    suspend fun installFromLink(link: String, confirm: suspend (EapkFile) -> Boolean = { true }): Boolean {
        val remote = updater.latest(link.trim()) ?: throw IllegalArgumentException("No .eapk file found at this link")
        return installRemote(remote, confirm)
    }

    suspend fun repository(url: String) = updater.repository(url)

    private suspend fun installRemote(remote: RemoteExtension, confirm: suspend (EapkFile) -> Boolean = { true }): Boolean {
        val temp = File(container.paths.cache, "ext-download-${UUID.randomUUID()}.eapk")
        try {
            updater.download(remote, temp)
            if (!confirm(withContext(Dispatchers.IO) { EapkFile.open(temp) })) return false
            val eapk = container.fileExtensions.install(temp)
            container.events.messages.emit(Message(tr("Installed {} {}", eapk.manifest.name, eapk.manifest.version)))
            return true
        } finally {
            temp.delete()
        }
    }

    companion object {
        /** The first page and the restored queue go first. */
        private const val FIRST_INSTALL_DELAY = 2_000L
        private const val MAX_RETRY_DELAY = 30 * 60_000L
        const val KEY_AUTO = "check_for_updates"
    }
}
