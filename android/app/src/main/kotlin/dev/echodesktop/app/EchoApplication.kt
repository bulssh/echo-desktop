package dev.echodesktop.app

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import dev.echodesktop.core.library.ShelfFilter
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.echodesktop.app.builtin.LocalCovers
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.app.voice.SongListening
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.i18n.KEY_LANGUAGE
import dev.echodesktop.app.logging.LogFile
import dev.echodesktop.app.ui.UiPrefs
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.Navigator
import dev.echodesktop.app.ui.SearchHistory
import dev.echodesktop.app.ui.ThemeStore
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.security.KeyFileCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jaudiotagger.tag.TagOptionSingleton
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** What lives as long as the process: the services of Echo, whether its screen is open or not. */
class EchoApplication : Application() {
    /** What the interface keeps when its activity is closed while music plays. */
    class Session(val container: AppContainer) {
        val navigator = Navigator()
        val actions = AppActions(container, navigator)
        val themeStore = ThemeStore(container.settings.app)
        val history = SearchHistory(container.settings.app)
    }

    private val _session = MutableStateFlow<Session?>(null)

    /** Null while the services are being built, or when they cannot be: see [failure]. */
    val session: StateFlow<Session?> = _session
    val failure = MutableStateFlow<Throwable?>(null)
    private val started = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        instance = this
        val paths = AppPaths(File(filesDir, "echo"), musicFolder())
        LogFile.open(paths.logs)
        val log = LoggerFactory.getLogger("Echo")
        log.info("Starting {} {} (Android {}, {})", AppInfo.NAME, AppInfo.VERSION, Build.VERSION.RELEASE, Build.SUPPORTED_ABIS.firstOrNull())
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            log.error("Uncaught exception in {}", thread.name, e)
            val container = _session.value?.container
            // An extension that fails on a thread of its own does not take the music away.
            if (thread === mainLooper.thread || e is VirtualMachineError || container == null) previous?.uncaughtException(thread, e)
            else container.events.errors.tryEmit(e)
        }
        TagOptionSingleton.getInstance().isAndroid = true
        // The first launch opens in Material 3, as on the desktop; there is no notice to choose here.
        File(paths.settings, "settings.json").let { if (it.exists()) Look.peek(it) else Look.firstLaunch() }
        Thread({
            runCatching {
                paths.create()
                val container = AppContainer(paths, KeyFileCipher(File(paths.settings, "data.key"), KeystoreProtector))
                container.player?.preparesNext = true
                container.player?.findSongs = { id, words -> songs(container, id, words) }
                val settings = container.settings.app
                ImageCache.install(File(paths.cache, "images"), settings)
                LocalCovers.install(File(paths.cache, "local-covers"))
                I18n.select(settings.getString(KEY_LANGUAGE) ?: "system")
                Look.load(settings)
                // Versions under test left the technical tools open: they start hidden, once.
                if (settings.getBoolean(KEY_TOOLS_HIDDEN) != true) {
                    settings.putBoolean(UiPrefs.KEY_DEVELOPER_MODE, false)
                    settings.putBoolean(KEY_TOOLS_HIDDEN, true)
                }
                LogFile.detailed = UiPrefs.developerMode(settings)
                if (settings.getBoolean(Look.KEY_OFFER) == true) settings.putBoolean(Look.KEY_OFFER, false)
                EnergySaver.prepare()
                SongListening.start(settings)
                Session(container)
            }.onSuccess { _session.value = it }.onFailure { log.error("Fatal start-up error", it); failure.value = it }
        }, "services").start()
    }

    /** Songs that a source finds; its tab of songs has more of them than its first page. */
    private suspend fun songs(container: AppContainer, extensionId: String, words: String): List<Track> {
        val extension = container.extensions.music.value.find { it.id == extensionId } ?: return emptyList()
        return extension.getIf<SearchFeedClient, List<Track>> {
            val feed = loadSearchFeed(words)
            val tab = feed.notSortTabs.find { tab -> listOf("song", "track", "titre").any { it in tab.id.lowercase() || it in tab.title.lowercase() } } ?: feed.notSortTabs.firstOrNull()
            ShelfFilter.tracks(feed.getPagedData(tab).pagedData.loadPage(null).data)
        }.getOrThrow().orEmpty()
    }

    /** Extensions and the saved queue load once the first picture is on screen. */
    fun startServices() {
        val container = _session.value?.container ?: return
        if (started.compareAndSet(false, true)) container.start()
    }

    /** Android ends the process without a word: the queue and its position are saved each time Echo leaves the screen. */
    fun saveQueue() {
        val container = _session.value?.container ?: return
        container.scope.launch { runCatching { container.player?.saveNow() } }
    }

    /** Downloads go in a folder of the phone that stays when Echo is removed, as soon as Echo may write there. */
    private fun musicFolder(): File {
        val shared = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val allowed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ||
            checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        return if (allowed) shared else getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: File(filesDir, "music")
    }

    companion object {
        private const val KEY_TOOLS_HIDDEN = "phone_tools_hidden"

        lateinit var instance: EchoApplication
            private set
    }
}
