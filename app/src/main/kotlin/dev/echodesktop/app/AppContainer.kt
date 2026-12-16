package dev.echodesktop.app

import dev.echodesktop.core.AppEvents
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.extensions.ExtensionManager
import dev.echodesktop.core.playback.AudioEngine
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.data.EncryptedUserStore
import dev.echodesktop.data.StoredSettings
import dev.echodesktop.extensions.FileExtensionSource
import dev.echodesktop.playback.StreamProxy
import dev.echodesktop.playback.mpv.MpvEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.TimeUnit

/** Builds and owns every service of the application (manual dependency injection). */
class AppContainer(val paths: AppPaths, cipher: SecretCipher) : AutoCloseable {
    private val log = LoggerFactory.getLogger(AppContainer::class.java)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val events = AppEvents()
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val settings = StoredSettings(paths, cipher)
    val users = EncryptedUserStore(File(paths.database, "accounts.bin"), cipher)
    val fileExtensions = FileExtensionSource(paths)
    val builtins = BuiltinExtensions(this)
    val extensions = ExtensionManager(
        sources = listOf(builtins, fileExtensions),
        settings = settings.app,
        extensionSettings = settings,
        users = users,
        events = events,
    )
    val streamProxy = StreamProxy(http)

    /** Null when libmpv cannot be loaded; the UI then explains the problem. */
    val engine: AudioEngine? = try {
        MpvEngine(File(paths.cache, "mpv"))
    } catch (e: Throwable) {
        log.error("Audio engine unavailable", e)
        null
    }

    val audio = AudioPrefs(settings.app, engine)

    val player: PlayerController? = engine?.let {
        PlayerController(extensions, it, streamProxy, settings.app, events, File(paths.database, "queue.json"), scope)
    }

    fun start() {
        scope.launch {
            runCatching { fileExtensions.refresh() }.onFailure { log.error("Cannot scan extensions", it) }
            builtins.refresh()
            audio.apply()
            player?.restore()
        }
    }

    override fun close() {
        runCatching { kotlinx.coroutines.runBlocking { player?.saveNow() } }
        runCatching { engine?.close() }
        runCatching { streamProxy.close() }
    }
}
