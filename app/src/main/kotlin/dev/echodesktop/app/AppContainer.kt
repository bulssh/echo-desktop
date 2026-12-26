package dev.echodesktop.app

import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.core.AppConfig
import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.DownloadClient
import dev.brahmkshatriya.echo.common.clients.PlaylistClient
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.NetworkConnection
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.builtin.LocalCovers
import dev.echodesktop.app.i18n.trCount
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.builtin.UnifiedExtension
import dev.echodesktop.core.AppEvents
import dev.echodesktop.core.downloads.DownloadEnvironment
import dev.echodesktop.core.downloads.DownloadManager
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.extensions.ExtensionManager
import dev.echodesktop.core.playback.AudioEngine
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.SystemMediaControls
import dev.echodesktop.core.playback.systemMedia
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.data.EncryptedUserStore
import dev.echodesktop.data.StoredSettings
import dev.echodesktop.extensions.FileExtensionSource
import dev.echodesktop.platformwindows.OutputLoss
import dev.echodesktop.platformwindows.WindowsAudioOutput
import dev.echodesktop.platformwindows.WindowsMediaControls
import dev.echodesktop.platformwindows.WindowsPlatform
import dev.echodesktop.playback.StreamProxy
import dev.echodesktop.playback.mpv.MpvEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Builds and owns every service of the application (manual dependency injection). */
class AppContainer(
    val paths: AppPaths,
    cipher: SecretCipher,
    /** mpv audio output driver; null lets mpv choose. Tests without a sound card ask for "null". */
    audioOutput: String? = null,
    /** More extensions than the built-in and installed ones, for tests. */
    moreExtensions: List<dev.echodesktop.core.extensions.ExtensionSource> = emptyList(),
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(AppContainer::class.java)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val events = AppEvents()

    /** What to say at the end of a series of downloads, for a notification. */
    val downloadsDone = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Requests from the command line, `echo://` links and later launches. */
    val launchRequests = kotlinx.coroutines.flow.MutableSharedFlow<List<LaunchRequest>>(replay = 1, extraBufferCapacity = 8)
    /** Operational settings: bundled `app.json`, overridable in `config.json` of the data folder. */
    val config: AppConfig = AppConfig.load(
        AppContainer::class.java.getResource("/app.json")?.readText(),
        File(paths.root, "config.json"),
    )

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(config.network.connectTimeoutSeconds.toLong(), TimeUnit.SECONDS)
        .readTimeout(config.network.readTimeoutSeconds.toLong(), TimeUnit.SECONDS)
        // Counts received bytes for the resource monitor (one addition per read).
        .addNetworkInterceptor(dev.echodesktop.playback.TrafficInterceptor())
        .eventListenerFactory(dev.echodesktop.playback.NetworkTrace.factory("app"))
        .build()

    init { WordServices.install(http) }

    /** Finds when each word is sung in the songs that are played; its models come with the installer. */
    val heardWords = dev.echodesktop.voice.HeardWords(
        File(paths.cache, "word-times"),
        dev.echodesktop.voice.VoiceListener(File(System.getProperty("compose.application.resources.dir").orEmpty(), "voice")),
        { source, target, stopped -> dev.echodesktop.playback.mpv.SoundDecoder.decode(source, target, stopped) },
    ).also { WordServices.heard = it }

    val settings = StoredSettings(paths, cipher)
    val users = EncryptedUserStore(File(paths.database, "accounts.bin"), cipher)
    val fileExtensions = FileExtensionSource(paths)
    val builtins = BuiltinExtensions(this, cipher)
    /** Embedded browser, created lazily (Chromium is downloaded on first use). */
    val web = dev.echodesktop.app.web.JcefWebView(File(paths.root, "chromium"), File(paths.cache, "web"))

    val extensions = ExtensionManager(
        sources = listOf(builtins, fileExtensions) + moreExtensions,
        settings = settings.app,
        extensionSettings = settings,
        users = users,
        events = events,
        webViewClientFactory = dev.echodesktop.core.extensions.WebViewClientFactory { metadata -> web.clientFor(metadata.name) },
    )

    init {
        dev.echodesktop.app.ui.components.PlaylistCovers.install(File(paths.cache, "playlist-covers")) { id, playlist -> firstTracks(id, playlist) }
        dev.echodesktop.app.ui.components.MissingCovers.install(File(paths.cache, "found-covers"), ::coverServices)
    }

    /**
     * The service to look in for a song heard on the radio: Deezer, else the first one that can be searched.
     * The sources without likes are stations themselves; the library of this computer does not know every song.
     */
    suspend fun songService(): dev.brahmkshatriya.echo.common.MusicExtension? = extensions.music.value
        .filter { it.isEnabled && it.id != OfflineExtension.ID && it.id != UnifiedExtension.ID }
        .sortedByDescending { it.id == dev.echodesktop.app.ui.components.MissingCovers.EXTENSION }
        .firstOrNull {
            val client = it.instance.value().getOrNull()
            client is dev.brahmkshatriya.echo.common.clients.SearchFeedClient && client is dev.brahmkshatriya.echo.common.clients.LikeClient
        }

    /** The music extensions that can have the covers a service lacks, that service first. */
    private fun coverServices(): List<dev.echodesktop.app.ui.components.MissingCovers.Service> {
        val own = setOf(dev.echodesktop.app.builtin.UnifiedExtension.ID, dev.echodesktop.app.builtin.OfflineExtension.ID)
        return extensions.music.value.filter { it.isEnabled && it.id !in own }
            .sortedBy { it.id != dev.echodesktop.app.ui.components.MissingCovers.EXTENSION }
            .map { extension -> dev.echodesktop.app.ui.components.MissingCovers.Service(extension.id) { searchForCovers(extension, it) } }
    }

    /** First results of [extension]. */
    private suspend fun searchForCovers(extension: dev.brahmkshatriya.echo.common.MusicExtension, query: String): List<EchoMediaItem> {
        return extension.getAs<dev.brahmkshatriya.echo.common.clients.SearchFeedClient, List<EchoMediaItem>> {
            val feed = loadSearchFeed(query)
            // The first page shows a few results of each kind; the tab of the tracks has more of them.
            val tabs = listOf(feed.notSortTabs.firstOrNull()) + listOfNotNull(feed.notSortTabs.drop(1).find { it.id.contains("track", ignoreCase = true) })
            tabs.flatMap { feed.getPagedData(it).pagedData.loadPage(null).data }.flatMap { shelf ->
                when (shelf) {
                    is dev.brahmkshatriya.echo.common.models.Shelf.Lists.Tracks -> shelf.list
                    is dev.brahmkshatriya.echo.common.models.Shelf.Lists.Items -> shelf.list
                    is dev.brahmkshatriya.echo.common.models.Shelf.Item -> listOf(shelf.media)
                    else -> emptyList()
                }
            }
        }.getOrThrow()
    }

    private suspend fun firstTracks(extensionId: String, playlist: dev.brahmkshatriya.echo.common.models.Playlist): List<dev.brahmkshatriya.echo.common.models.Track> {
        val extension = extensions.music.value.find { it.id == extensionId } ?: return emptyList()
        return extension.getIf<dev.brahmkshatriya.echo.common.clients.PlaylistClient, List<dev.brahmkshatriya.echo.common.models.Track>> {
            val feed = loadTracks(loadPlaylist(playlist))
            feed.getPagedData(feed.notSortTabs.firstOrNull()).pagedData.loadPage(null).data
        }.getOrThrow().orEmpty() // Radio Browser shows lists, but opens none.
    }

    val streamCache = dev.echodesktop.playback.StreamCache(File(paths.cache, "streams")) { dev.echodesktop.app.PlaybackCache.sizeMb(settings.app) * 1024L * 1024L }
    val streamProxy = StreamProxy(http.newBuilder().eventListenerFactory(dev.echodesktop.playback.NetworkTrace.factory("stream")).build(), config.playback.resumeAttempts, streamCache).also { WordServices.streams = it }

    /** Null when libmpv cannot be loaded; the UI then explains the problem. */
    val engine: AudioEngine? = try {
        MpvEngine(
            File(paths.cache, "mpv"), audioOutput = audioOutput,
            bufferMb = config.playback.bufferMb, networkTimeoutSeconds = config.playback.networkTimeoutSeconds,
        )
    } catch (e: Throwable) {
        log.error("Audio engine unavailable", e)
        null
    }

    val audio = AudioPrefs(
        settings.app, engine,
        dev.echodesktop.core.playback.TrackAudioStore(dev.echodesktop.core.settings.KeyValueStore(File(paths.settings, "track-audio.json"))),
    )

    /** Favourites of the sources without likes of their own; encrypted like the other tracks of a service. */
    val favourites = dev.echodesktop.core.library.Favourites(File(paths.database, "playlists/favourites"), cipher)

    val player: PlayerController? = engine?.let {
        PlayerController(extensions, it, streamProxy, settings.app, events, File(paths.database, "queue.json"), scope, cipher = cipher, favourites = favourites)
    }

    /** Keyboard media keys, headset buttons and the Windows media overlay. */
    private val mediaControls: SystemMediaControls? = player?.takeIf { WindowsPlatform.isWindows }?.let {
        WindowsMediaControls(onCommand = it::onRemoteCommand, onSeek = it::seekTo)
    }

    val downloads = DownloadManager(
        env = object : DownloadEnvironment {
            override suspend fun downloaders(): List<Extension<*>> = extensions.misc.value.filter { ext ->
                ext.isEnabled && ext.instance.value().getOrNull() is DownloadClient
            }
            override suspend fun musicExtension(id: String): Extension<*>? = extensions.music.value.find { it.id == id && it.isEnabled }
            override fun wordServices() = WordServices.all.takeIf { dev.echodesktop.app.ui.m3.Look.material3 }
            override suspend fun lyricsExtensions(): List<Extension<*>> = extensions.lyrics.value.filter { it.isEnabled }
        },
        events = events,
        stateFile = File(paths.database, "downloads.json"),
        downloadsDir = paths.downloads,
        scope = scope,
        cipher = cipher,
    ).apply {
        onCompleted = { file ->
            (builtins.unified.value as? UnifiedExtension)?.let { unified ->
                val done = tasks.value.lastOrNull { it.file == file.absolutePath }?.context
                runCatching { if (done != null) unified.addDownload(done, tasks.value.map { it.context }) }
                    .onFailure { log.warn("Cannot add a download to its playlist", it) }
            }
            rescanLocalMusic()
        }
    }

    init {
        player?.songDetails = { song -> songService()?.let { song.completedWith(searchForCovers(it, song.query).filterIsInstance<Track>()) } ?: song }
        // TrackMix also draws from the local library when the Offline extension is enabled.
        player?.trackMixer?.providers = listOf(
            dev.echodesktop.core.playback.mix.MixCandidateProvider { query ->
                val enabled = extensions.music.value.any { it.id == OfflineExtension.ID && it.isEnabled }
                if (!enabled) emptyList() else (builtins.offline.value as? OfflineExtension)?.mixCandidates(query).orEmpty()
            },
        )
        // Covers of local and downloaded tracks of a saved queue, registered again for this run.
        player?.restoredCover = restoredCover@{ extensionId, track ->
            val offline = builtins.offline.value as? OfflineExtension
            val keep = extensionId != OfflineExtension.ID && track.cover != null // a source's own cover
            if (keep) return@restoredCover null
            // A local track (its id is its path), or a track of a source that was downloaded.
            val file = if (extensionId == OfflineExtension.ID) File(track.id) else player.downloadedFile.invoke(extensionId, track)
            (if (extensionId == OfflineExtension.ID) offline?.coverOf(track) else null)
                ?: file?.takeIf { it.isFile }?.let { f ->
                    dev.echodesktop.app.builtin.LocalCovers.downloadCovers[dev.echodesktop.app.builtin.LocalCovers.pathKey(f.path)]
                        ?: dev.echodesktop.app.builtin.LocalCovers.imageFor("file\u0000" + f.path, f.path)
                }
        }
        // Downloaded tracks are played from disk rather than streamed.
        player?.downloadedFile = { extensionId, track ->
            // A download made in the service is also the one of the same track in Unified, and the other way round.
            val source = UnifiedExtension.sourceOf(extensionId, track)
            downloads.tasks.value.lastOrNull {
                it.status == dev.echodesktop.core.downloads.DownloadTask.Status.Completed &&
                    it.context.track.id == track.id && UnifiedExtension.sourceOf(it.context.extensionId, it.context.track) == source
            }?.file?.let(::File)
        }
    }

    /** Looks through the music folders again (new download, F5). */
    suspend fun rescanLocalMusic() {
        (builtins.offline.value as? OfflineExtension)?.ensureScanned(force = true)
    }

    /** Loads every track of an album or playlist (used by downloads and "play all"). */
    suspend fun loadTracks(extensionId: String, item: EchoMediaItem): List<Track> {
        val ext = extensions.music.value.find { it.id == extensionId } ?: error("Extension $extensionId is not available")
        return when (item) {
            is Track -> listOf(item)
            is Album -> ext.getAs<AlbumClient, List<Track>> { loadTracks(loadAlbum(item))?.loadAll().orEmpty() }.getOrThrow()
            is Playlist -> ext.getAs<PlaylistClient, List<Track>> { loadTracks(loadPlaylist(item)).loadAll() }.getOrThrow()
            else -> throw IllegalArgumentException("This item cannot be downloaded")
        }
    }

    val extensionUpdates = ExtensionUpdates(this)

    fun start() {
        // Covers of downloaded files for the Offline library and the saved queue (before either is shown).
        fun downloadCovers(tasks: List<dev.echodesktop.core.downloads.DownloadTask>) = tasks
            .filter { it.status == dev.echodesktop.core.downloads.DownloadTask.Status.Completed && it.file != null }
            .mapNotNull { t -> (t.context.track.cover ?: t.context.track.album?.cover)?.let { dev.echodesktop.app.builtin.LocalCovers.pathKey(t.file!!) to it } }
            .toMap()
        dev.echodesktop.app.builtin.LocalCovers.downloadCovers = downloadCovers(downloads.tasks.value)
        scope.launch { downloads.tasks.collectLatest { dev.echodesktop.app.builtin.LocalCovers.downloadCovers = downloadCovers(it) } }
        if (WindowsPlatform.isWindows && engine != null && player != null) watchOutput(engine, player)
        // Limited connection (phone hotspot…): the stream quality and the extensions follow it.
        if (WindowsPlatform.isWindows) scope.launch(Dispatchers.IO) {
            while (true) {
                events.network.value = if (dev.echodesktop.platformwindows.WindowsNetwork.isMetered()) NetworkConnection.Metered else NetworkConnection.Unmetered
                delay(60_000)
            }
        }
        scope.launch {
            val batch = dev.echodesktop.core.downloads.DownloadBatch()
            downloads.tasks.collect { tasks ->
                batch.look(tasks)?.let {
                    val text = trCount(it, "{} track downloaded", "{} tracks downloaded")
                    events.messages.emit(Message(text))
                    downloadsDone.emit(text)
                }
            }
        }
        dev.echodesktop.app.energy.EnergySaver.start(settings.app, scope) { low -> engine?.setLowPower(low) }
        scope.launch {
            runCatching { fileExtensions.refresh() }.onFailure { log.error("Cannot scan extensions", it) }
            builtins.refresh()
            audio.apply()
            player?.let { player ->
                scope.launch {
                    player.state.map { state -> state.current?.let { it.extensionId to it.track.id } }.distinctUntilChanged()
                        .collect { current -> current?.let { (extensionId, id) -> audio.follow(extensionId, id) } }
                }
            }
            player?.restore()
            mediaControls?.let { controls -> scope.launch { publishMedia(controls) } }
            downloads.resume()
            extensionUpdates.startAutoCheck()
            dev.echodesktop.app.telemetry.AppTelemetry.startupStep("ready", dev.echodesktop.app.StartupTimer.sinceLaunch())
        }
    }

    /** Pauses when the headphones being used go away, rather than playing on the speakers. */
    private fun watchOutput(engine: AudioEngine, player: PlayerController) {
        // Windows wants its audio objects used from the thread that opened them.
        val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "audio-output").apply { isDaemon = true } }.asCoroutineDispatcher()
        scope.launch(thread) {
            engine.state.map { !it.isPaused && !it.isIdle }.distinctUntilChanged().collectLatest { playing ->
                if (!playing) return@collectLatest
                try {
                    WindowsAudioOutput().use { output ->
                        val loss = OutputLoss(output::isActive)
                        while (true) {
                            if (loss.look(output.defaultId()) && settings.app.getBoolean(KEY_PAUSE_ON_DISCONNECT) != false) {
                                log.info("The audio output in use is gone: paused")
                                player.pause()
                            }
                            delay(500)
                        }
                    }
                } catch (e: IllegalStateException) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    log.warn("The audio output cannot be watched", e)
                }
            }
        }
    }

    private suspend fun publishMedia(controls: SystemMediaControls) {
        player?.systemMedia()?.collectLatest { state ->
            // The cover of a local file is extracted on demand: the title does not wait for it.
            val file = state?.cover?.takeIf { it.startsWith("file:") }?.let { File(java.net.URI(it)) }
            if (state != null && file?.isFile == false) {
                controls.update(state.copy(cover = null))
                if (!withContext(Dispatchers.IO) { LocalCovers.ensure(file) }) return@collectLatest
            }
            controls.update(state)
        }
    }

    override fun close() {
        // First: the end of the listening is recorded with its real position.
        runCatching { Telemetry.backend?.close("quit") }
        runCatching { kotlinx.coroutines.runBlocking { player?.saveNow() } }
        runCatching { mediaControls?.close() }
        runCatching { engine?.close() }
        runCatching { streamProxy.close() }
        runCatching { web.close() }
    }
}
