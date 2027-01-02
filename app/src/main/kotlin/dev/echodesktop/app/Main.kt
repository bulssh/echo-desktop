package dev.echodesktop.app

import dev.echodesktop.app.ui.m3.frame
import dev.echodesktop.app.platform.ChosenIcon
import dev.echodesktop.app.ui.m3.FlowerArt
import dev.echodesktop.app.ui.components.SIZES
import dev.echodesktop.app.ui.components.VinylArt
import dev.echodesktop.app.ui.components.frame
import dev.echodesktop.app.ui.isDark
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.app.telemetry.WindowTelemetry
import dev.echodesktop.app.telemetry.AppTelemetry
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import dev.echodesktop.app.ui.App
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.EchoTheme
import dev.echodesktop.app.ui.Navigator
import dev.echodesktop.app.ui.Screen
import dev.echodesktop.app.ui.SearchHistory
import dev.echodesktop.app.ui.ThemeStore
import dev.echodesktop.app.ui.acceptFiles
import dev.echodesktop.app.ui.components.isPlayPauseShortcut
import dev.echodesktop.app.ui.components.rememberTypingGuard
import dev.echodesktop.app.ui.latestKeyHandler
import dev.echodesktop.app.ui.player.MiniPlayer
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.security.KeyFileCipher
import dev.echodesktop.core.security.KeyProtector
import dev.echodesktop.platformwindows.Dpapi
import dev.echodesktop.platformwindows.ProtocolRegistration
import org.slf4j.LoggerFactory
import org.slf4j.bridge.SLF4JBridgeHandler
import java.io.File
import javax.swing.JOptionPane
import kotlin.system.exitProcess

private const val MAX_REQUEST = 300

/** Set by the build, which runs the packaged application once to list the classes it loads (startupClasses in app/build.gradle.kts). */
private val TRAINING_RUN = System.getProperty("echo.training") == "true"

/** Closes the launcher splash (-splash) when no window will replace it. */
private fun closeSplash() {
    runCatching { java.awt.SplashScreen.getSplashScreen()?.close() }
}

/** What the interface keeps for as long as the application runs. */
private data class Session(
    val navigator: Navigator,
    val actions: AppActions,
    val themeStore: ThemeStore,
    val history: SearchHistory,
) {
    constructor(container: AppContainer, navigator: Navigator = Navigator()) : this(
        navigator, AppActions(container, navigator), ThemeStore(container.settings.app), SearchHistory(container.settings.app),
    )
}

private fun tellCannotStart(paths: AppPaths, e: Throwable) {
    closeSplash()
    SystemLook.use()
    JOptionPane.showMessageDialog(null, "Echo Desktop could not start: ${e.message}\nDetails are in ${paths.logs}", AppInfo.NAME, JOptionPane.ERROR_MESSAGE)
}

/** Builds every service, or tells the user why it cannot be done and returns null. */
private fun buildServices(paths: AppPaths, log: org.slf4j.Logger): AppContainer? {
    val container = try {
        val protector: KeyProtector = if (Dpapi.isAvailable) Dpapi else KeyProtector.None
        AppContainer(paths, KeyFileCipher(File(paths.settings, "data.key"), protector))
    } catch (e: Throwable) {
        log.error("Fatal start-up error", e)
        tellCannotStart(paths, e)
        return null
    }
    // No silent crash: every uncaught error is logged and shown to the user.
    Thread.setDefaultUncaughtExceptionHandler { thread, e ->
        log.error("Uncaught exception in {}", thread.name, e)
        Telemetry.event("error.uncaught") { critical = true; error = e; message = "${thread.name}: ${e.message}" }
        if (e is VirtualMachineError) return@setDefaultUncaughtExceptionHandler
        container.events.errors.tryEmit(e)
    }
    runCatching { ImageCache.install(java.io.File(paths.cache, "images"), container.settings.app) }
    runCatching { dev.echodesktop.app.builtin.LocalCovers.install(java.io.File(paths.cache, "local-covers")) }
        .onFailure { log.warn("Image cache unavailable", it) }
    dev.echodesktop.app.i18n.I18n.select(container.settings.app.getString(dev.echodesktop.app.i18n.KEY_LANGUAGE) ?: "system")
    AppTelemetry.connect(container)
    dev.echodesktop.app.ui.m3.Look.load(container.settings.app)
    // Its states must exist before the interface and the power check, on another thread, share them.
    dev.echodesktop.app.energy.EnergySaver.prepare()
    return container
}

/** Logging, then what must be recorded from the very start. The first logger takes about 0.1 s to set up. */
private fun startLogging(paths: AppPaths, args: Array<String>, mainEntered: Long): org.slf4j.Logger {
    // ffmpeg-kit calls of extensions (EchoDown) run with ffmpeg.exe when available.
    dev.echodesktop.shim.NativeBridge.ffmpeg = { dev.echodesktop.playback.FfmpegLocator().find() }
    val log = LoggerFactory.getLogger("EchoDesktop")
    log.info("Starting {} {} (Java {} {}, {} {} {})", AppInfo.NAME, AppInfo.VERSION, System.getProperty("java.version"),
        System.getProperty("java.vendor"), System.getProperty("os.name"), System.getProperty("os.version"), System.getProperty("os.arch"))
    val loggingReady = StartupTimer.sinceLaunch()
    log.info("Startup: main entered {} ms, logging ready {} ms after launch", mainEntered, loggingReady)
    // Java starts much slower without its class archive, and says nothing when it refuses one.
    log.info("Startup: class archive {}", if (StartupArchive.inUse()) "used" else "not used")
    // Also in the training run, so that its classes are in the start-up archive.
    AppTelemetry.install(paths, args.toList(), StartupTimer.launched)
    AppTelemetry.startupStep("main", mainEntered)
    AppTelemetry.startupStep("logging", loggingReady)
    // Screen queries take up to a second on multi-monitor set-ups: off the start-up path.
    Thread({ logEnvironment(log) }, "environment-log").apply { isDaemon = true }.start()
    CpuWatch.start(log)
    with(dev.echodesktop.app.ui.components.PerfFlags) {
        log.info("Perf flags: blurCache={} lyricsFade={} ecoQos={}", blurCache, lyricsFade, ecoQos)
    }
    StartupTimer.reportTo(log)
    return log
}

fun main(args: Array<String>) {
    val mainEntered = StartupTimer.sinceLaunch()
    // Started by Windows at sign-in: stay hidden in the tray until the user opens Echo. The
    // launcher's splash closes when the window shows; a start hidden in the tray has none.
    val background = dev.echodesktop.platformwindows.AutoStart.BACKGROUND_ARG in args
    if (background) closeSplash()
    val paths = AppPaths.default()
    paths.logs.mkdirs()
    // Named here, the logging library is not searched for in every jar.
    System.setProperty("slf4j.provider", "ch.qos.logback.classic.spi.LogbackServiceProvider")
    System.setProperty("slf4j.internal.verbosity", "WARN")
    // Must be set before the first logger is created (used by logback.xml).
    System.setProperty("echo.logDir", paths.logs.absolutePath)
    // Native libraries shipped with the installer (libmpv, ONNX Runtime) live in the resources folder.
    System.getProperty("compose.application.resources.dir")?.let { dir ->
        val current = System.getProperty("jna.library.path")
        System.setProperty("jna.library.path", listOfNotNull(dir, current).joinToString(File.pathSeparator))
        // JNA would write its library to a temporary file at each launch, which takes about 0.2 s.
        if (File(dir, "jnidispatch.dll").isFile) System.setProperty("jna.boot.library.path", dir)
        if (File(dir, "onnxruntime.dll").isFile) System.setProperty("onnxruntime.native.path", dir)
    }
    if (!background) StartupSplash.start()
    val instance = SingleInstance(paths.root)
    if (!instance.tryAcquire()) {
        // Another window is running: hand it the arguments and quit.
        if (instance.forward(args.toList())) {
            closeSplash()
            return
        }
    }
    StartupTimer.step("only instance", "instance")
    // A short id per run, on every log line, to tell sessions apart in the files (a secure random
    // number would load the whole security library first).
    System.setProperty("echo.session", "%08x".format(kotlin.random.Random.nextInt()))
    SystemLook.skipAtStart()
    // The icon and the window come before the settings: the look is read apart.
    File(paths.settings, "settings.json").let { if (it.exists()) dev.echodesktop.app.ui.m3.Look.peek(it) else dev.echodesktop.app.ui.m3.Look.firstLaunch() }
    ChosenIcon.peek(File(paths.settings, "settings.json"))
    StartupSplash.look.complete(dev.echodesktop.app.ui.m3.Look.material3)
    StartupTimer.step("look known", "look")
    // Slow, independent pieces load side by side while the services below are built (not in a
    // launch that only hands its arguments over to the running window).
    StartupWarmUp.start()
    val launchArgs = args.filter { it != dev.echodesktop.platformwindows.AutoStart.BACKGROUND_ARG }
    // Logging and the services are set up while the interface thread creates the window: each takes
    // a few tenths of a second and neither needs the other.
    val services = kotlinx.coroutines.flow.MutableStateFlow<AppContainer?>(null)
    // Extensions, player restore and downloads start once the first frame is on screen, so they
    // don't compete with the window for the CPU (a tray start has no frame: start right away).
    val servicesStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    val startServices: (AppContainer) -> Unit = { if (servicesStarted.compareAndSet(false, true)) it.start(addExtensions = !TRAINING_RUN) }
    Thread({
        // The window stays hidden until the services are there: a failure must be seen, not wait forever.
        val log = runCatching { startLogging(paths, args, mainEntered) }
            .getOrElse { tellCannotStart(paths, it); exitProcess(1) }
        val container = buildServices(paths, log) ?: exitProcess(1)
        StartupTimer.step("services ready", "services")
        services.value = container
        // Java's own logger, that a few libraries use: it opens every jar to find its texts.
        SLF4JBridgeHandler.removeHandlersForRootLogger()
        SLF4JBridgeHandler.install()
        if (background) startServices(container)
        instance.listen { received -> container.launchRequests.tryEmit(DeepLinks.parse(received)) }
        if (!background || launchArgs.isNotEmpty()) container.launchRequests.tryEmit(DeepLinks.parse(launchArgs))
        // Registry work off the start-up path (JNA + registry calls take a noticeable moment).
        if (!TRAINING_RUN) {
            val launcher = ProtocolRegistration.launcher()
            launcher?.let(ProtocolRegistration::register)
            dev.echodesktop.platformwindows.AutoStart.set(launcher, container.settings.app.getBoolean(KEY_INSTANT_OPEN) ?: true)
            StartupArchive.prepareLater()
            runCatching { dev.echodesktop.app.ui.m3.TaskbarFlower.updateShortcuts(paths.settings) }
                .onFailure { log.warn("The icon of the shortcuts was not updated", it) }
        }
    }, "services").start()

    application(exitProcessOnExit = true) {
        remember { StartupTimer.step("compose application", "compose") }
        // Never larger than the screen minus the taskbar (a 1280x800 window overflowed a 1366x768
        // laptop at 125 %): centred, and maximized when the screen is too small for a comfortable size.
        val windowState = remember {
            val usable = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
            val width = minOf(1280f, usable.width * 0.92f)
            val height = minOf(800f, usable.height * 0.92f)
            androidx.compose.ui.window.WindowState(
                placement = if (usable.width < 1100 || usable.height < 700) {
                    androidx.compose.ui.window.WindowPlacement.Maximized
                } else {
                    androidx.compose.ui.window.WindowPlacement.Floating
                },
                position = androidx.compose.ui.window.WindowPosition(androidx.compose.ui.Alignment.Center),
                size = DpSize(width.dp, height.dp),
            )
        }
        // Never read directly while drawing: what the services created meanwhile would not exist yet for
        // the drawing under way ("Reading a state that was created after the snapshot was taken").
        val container = services.collectAsState(initial = null).value
        val chosenIcon by ChosenIcon.state.collectAsState()
        val appIcon = remember(chosenIcon) { AppIcon.painter(chosenIcon) }
        var windowVisible by remember { mutableStateOf(!background) }
        // The logo opens again each time Echo comes back from the notification area.
        remember(windowVisible) { if (!windowVisible) dev.echodesktop.app.ui.m3.FlowerLaunch.pending = true }
        // Bumped to bring the main window to the front (the mini player's "open the main window").
        var raiseMain by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        // Everything that needs the services; null while they are being built.
        val session = remember(container) { container?.let { Session(it) } }
        // "close_player" (Android key): when off, closing the window keeps the music playing in the tray.
        val settingsVersionTray = container?.settings?.app?.changes?.collectAsState()?.value
        val stopOnClose = remember(container, settingsVersionTray) { container?.settings?.app?.getBoolean(KEY_CLOSE_PLAYER) ?: true }
        val instantOpen = remember(container, settingsVersionTray) { container?.settings?.app?.getBoolean(KEY_INSTANT_OPEN) ?: true }
        val keepInTray = (instantOpen || !stopOnClose) && androidx.compose.ui.window.isTraySupported
        // Started hidden, but nothing would be left to open the window from.
        LaunchedEffect(container) { if (container != null && !keepInTray) windowVisible = true }
        val quit = {
            container?.close()
            instance.close()
            exitApplication()
        }
        // The queue and the position are saved by the close; the new Echo can only start once this one has let go.
        val restart = {
            container?.close()
            instance.close()
            dev.echodesktop.platformwindows.ProtocolRegistration.launcher()?.let { exe ->
                runCatching { ProcessBuilder(exe.path).start() }.onFailure { LoggerFactory.getLogger("EchoDesktop").error("Echo could not restart", it) }
            }
            exitApplication()
        }
        androidx.compose.runtime.SideEffect { session?.actions?.restart = restart }
        // The notification icon waits for the first frame: creating it holds the interface back.
        var shown by remember { mutableStateOf(background) }
        if (shown && keepInTray && container != null) {
            if (appIcon != null) {
                val trayState = androidx.compose.ui.window.rememberTrayState()
                LaunchedEffect(container) {
                    container.downloadsDone.collect { text ->
                        // With Echo in front, the message inside the window is enough.
                        if (java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow == null) {
                            trayState.sendNotification(androidx.compose.ui.window.Notification(dev.echodesktop.app.i18n.tr("Downloads"), text))
                        }
                    }
                }
                Tray(
                    state = trayState,
                    icon = appIcon,
                    tooltip = AppInfo.NAME,
                    onAction = { windowVisible = true },
                    menu = {
                        Item(dev.echodesktop.app.i18n.tr("Show"), onClick = { windowVisible = true })
                        container.player?.let { p ->
                            Item(dev.echodesktop.app.i18n.tr("Play / pause"), onClick = { Telemetry.from("tray") { p.togglePlay() } })
                            Item(dev.echodesktop.app.i18n.tr("Next"), onClick = { Telemetry.from("tray") { p.next() } })
                            Item(dev.echodesktop.app.i18n.tr("Previous"), onClick = { Telemetry.from("tray") { p.previous() } })
                        }
                        Separator()
                        Item(dev.echodesktop.app.i18n.tr("Quit"), onClick = quit)
                    },
                )
            }
        }
        val typing = rememberTypingGuard()
        val spaceKey = remember { dev.echodesktop.app.ui.components.SpaceKey() }
        Window(
            onCloseRequest = {
                if (session?.actions?.miniPlayerOpen?.value == true) {
                    // The mini player stays on screen: the music goes on and only this window hides.
                    windowVisible = false
                } else if (keepInTray) {
                    windowVisible = false
                    if (stopOnClose) container?.player?.pause()
                } else {
                    quit()
                }
            },
            // Created right away, shown once there is something to draw (the splash stays until then).
            visible = windowVisible && session != null,
            state = windowState,
            title = AppInfo.NAME,
            icon = appIcon,
            // Before the focused element: a text field would take Alt+arrow as a move of its cursor.
            onPreviewKeyEvent = latestKeyHandler { e ->
                val navigator = session?.navigator
                val spacePlayer = container?.player
                if (spacePlayer != null && spaceKey.onKey(e.key, e.type, e.isCtrlPressed || e.isAltPressed, typing.isTyping) {
                        Telemetry.from("keyboard") { spacePlayer.togglePlay() }
                    }
                ) return@latestKeyHandler true
                if (e.type != KeyEventType.KeyDown || !e.isAltPressed || navigator == null) return@latestKeyHandler false
                Telemetry.from("keyboard") {
                    when (e.key) {
                        Key.DirectionLeft, Key.NumPadDirectionLeft -> { navigator.back(); true }
                        Key.DirectionRight, Key.NumPadDirectionRight -> { navigator.forward(); true }
                        else -> false
                    }
                }
            },
            onKeyEvent = latestKeyHandler { e ->
                if (e.type != KeyEventType.KeyDown || container == null || session == null) return@latestKeyHandler false
                val (navigator, actions) = session
                val player = container.player
                Telemetry.from("keyboard") { when {
                    // Escape: see EscapeKey. Here it would pass before the menus and the dialogs, which close on it.
                    e.key == Key.Back -> navigator.back()
                    e.key == Key.F5 -> { actions.refresh(); true }
                    e.key == Key.F11 -> { actions.nowPlayingOpen.value = !actions.nowPlayingOpen.value; true }
                    e.isCtrlPressed && (e.key == Key.F || e.key == Key.K) -> {
                        if (navigator.top != Screen.Search) navigator.root(Screen.Search)
                        dev.echodesktop.app.ui.SearchModel.requestFocus(); true
                    }
                    e.isCtrlPressed && e.key == Key.Comma -> { navigator.root(Screen.Settings); true }
                    isPlayPauseShortcut(e.key, e.isCtrlPressed, typing.isTyping) -> { player?.togglePlay(); player != null }
                    e.key == Key.MediaNext || (e.isCtrlPressed && e.key == Key.DirectionRight) -> { player?.next(); player != null }
                    e.key == Key.MediaPrevious || (e.isCtrlPressed && e.key == Key.DirectionLeft) -> { player?.previous(); player != null }
                    e.isCtrlPressed && e.key == Key.DirectionUp -> { container.audio.setVolume(container.audio.volume.value + 5); true }
                    e.isCtrlPressed && e.key == Key.DirectionDown -> { container.audio.setVolume(container.audio.volume.value - 5); true }
                    else -> false
                } }
            },
        ) {
            remember { StartupTimer.step("window created", "window") }
            LaunchedEffect(raiseMain) {
                if (raiseMain == 0) return@LaunchedEffect
                androidx.compose.runtime.withFrameNanos { }
                window.toFront()
                window.requestFocus()
            }
            // Any size down to a phone-like window stays usable (drawer sidebar, two-line bars).
            window.minimumSize = java.awt.Dimension(360, 360)
            if (container == null || session == null) return@Window
            remember { StartupTimer.step("window content", "window_content") }
            val (navigator, actions, themeStore, history) = session
            val theme by themeStore.settings.collectAsState()
            // Whole screen for the full-window player only: closing it brings the window back as it was.
            val playerOpen by actions.nowPlayingOpen.collectAsState()
            val fullScreen by actions.fullScreen.collectAsState()
            LaunchedEffect(playerOpen) { if (!playerOpen) actions.fullScreen.value = false }
            EscapeKey(enabled = fullScreen || playerOpen || navigator.canGoBack) {
                when {
                    actions.fullScreen.value -> actions.fullScreen.value = false
                    actions.nowPlayingOpen.value -> actions.nowPlayingOpen.value = false
                    else -> navigator.back()
                }
            }
            androidx.compose.runtime.DisposableEffect(Unit) {
                val fit = dev.echodesktop.app.ui.ScreenFit.follow(window)
                onDispose { fit.close() }
            }
            val wholeScreen = remember { dev.echodesktop.app.ui.WholeScreen(windowState) }
            LaunchedEffect(fullScreen) { if (fullScreen) wholeScreen.enter() else wholeScreen.leave() }
            LaunchedEffect(Unit) {
                androidx.compose.runtime.withFrameNanos { }
                StartupTimer.step("first frame", "first_frame")
                WindowTelemetry.watchMain(window)
                shown = true
                startServices(container)
                if (TRAINING_RUN) {
                    // Visit the main screens so their classes are listed, then quit cleanly.
                    for (screen in listOf(Screen.Search, Screen.Library, Screen.Offline, Screen.Downloads, Screen.History,
                        Screen.Extensions, Screen.Settings, Screen.Home)) {
                        navigator.root(screen)
                        kotlinx.coroutines.delay(1_500)
                    }
                    actions.nowPlayingOpen.value = true
                    kotlinx.coroutines.delay(1_500)
                    actions.nowPlayingOpen.value = false
                    kotlinx.coroutines.delay(2_000)
                    quit()
                }
            }
            // Taskbar icon: the vinyl turns while music plays (24 pre-drawn positions, ~13 updates per second).
            // Only "paused" is read here: collecting the whole engine state (position included)
            // recomposed the entire window several times a second during playback.
            val enginePaused = container.player?.engineState?.let { flow ->
                remember(flow) { flow.map { it.isPaused }.distinctUntilChanged() }.collectAsState(flow.value.isPaused).value
            }
            val hasCurrent = container.player?.state?.let { flow ->
                remember(flow) { flow.map { it.current != null }.distinctUntilChanged() }.collectAsState(flow.value.current != null).value
            } ?: false
            // The taskbar vinyl stays still in energy saver mode.
            val musicOn = hasCurrent && enginePaused == false
            val spinning = musicOn && !dev.echodesktop.app.energy.EnergySaver.active
            LaunchedEffect(spinning, windowVisible, chosenIcon) {
                dev.echodesktop.app.ui.components.VinylSpin.setPlaying(spinning)
                // Hidden in the tray: no taskbar button to animate, so no icon churn either.
                // The flower of the Material 3 look follows the player below, with its colours.
                if (!spinning || !windowVisible || chosenIcon != null || dev.echodesktop.app.ui.m3.Look.material3) return@LaunchedEffect
                val frames = TaskbarVinyl.frames()
                var shown = -1
                while (true) {
                    val step = (dev.echodesktop.app.ui.components.VinylSpin.angleAt() / TaskbarVinyl.STEP).toInt() % frames.size
                    if (step != shown) { window.iconImages = frames[step]; shown = step }
                    kotlinx.coroutines.delay(TaskbarVinyl.TICK_MS)
                }
            }
            if (!TRAINING_RUN && shown) {
                LaunchedEffect(container.player) { dev.echodesktop.app.ui.TaskbarControls.followPlayer(window, container) }
                LaunchedEffect(Unit) { dev.echodesktop.app.ui.TaskbarControls.followSources(container) }
                // The taskbar forgets the bar of a hidden window: followed again when it comes back.
                if (windowVisible) LaunchedEffect(Unit) { dev.echodesktop.app.ui.TaskbarControls.followDownloads(window, container) }
            }
            LaunchedEffect(Unit) {
                container.launchRequests.collect { requests ->
                    windowVisible = true
                    requests.forEach { request ->
                        Telemetry.event("app.launch_request") {
                            this["kind"] = request::class.simpleName
                            this["target"] = request.toString().take(MAX_REQUEST)
                        }
                    }
                    requests.forEach { LaunchHandler.handle(it, container, navigator, actions, window) }
                }
            }
            val shownTheme = dev.echodesktop.app.ui.withCoverColours(theme, container)
            val uiActive = windowVisible && !windowState.isMinimized
            androidx.compose.runtime.CompositionLocalProvider(dev.echodesktop.app.ui.components.LocalUiActive provides uiActive) {
            typing.Watch {
            EchoTheme(shownTheme, isSystemInDarkTheme()) {
                // Title bar in the plain colour under the interface.
                val scheme = androidx.compose.material3.MaterialTheme.colorScheme
                val caption = with(dev.echodesktop.app.ui.Tones) { if (scheme.background.alpha == 1f) scheme.background else if (scheme.isDark) Background else LightBackground }
                LaunchedEffect(caption, scheme.onBackground) {
                    dev.echodesktop.app.ui.WindowsTitleBar.apply(window, caption, scheme.onBackground, caption.luminance() < 0.5f)
                }
                // Not "primary", as in the window: this one can be seen on a light and on a dark taskbar.
                val own = chosenIcon as? ChosenIcon.Own
                val ofPlayer = if (dev.echodesktop.app.ui.m3.Look.material3) dev.echodesktop.app.ui.m3.FlowerColours(scheme.primaryContainer, scheme.onPrimaryContainer) else null
                val flower = (chosenIcon as? ChosenIcon.Shade)?.shade?.flower ?: ofPlayer.takeIf { own == null }
                if (!TRAINING_RUN && ofPlayer != null) LaunchedEffect(ofPlayer, chosenIcon) {
                    dev.echodesktop.app.ui.m3.TaskbarFlower.followShortcuts(container.paths.settings, ofPlayer)
                }
                LaunchedEffect(musicOn, flower, windowVisible, chosenIcon) {
                    if (!windowVisible) return@LaunchedEffect
                    if (own != null) dev.echodesktop.app.ui.m3.TaskbarFlower.show(window, own)
                    if (flower != null) dev.echodesktop.app.ui.m3.TaskbarFlower.follow(window, musicOn, flower, chosenIcon)
                }
                androidx.compose.foundation.layout.Box(
                    with(WindowTelemetry) { androidx.compose.ui.Modifier.countFrames() }
                        .then(spaceKey.watchPointer)
                        .acceptFiles { files -> container.launchRequests.tryEmit(DeepLinks.parse(files.map { it.path })) },
                ) {
                    App(container, navigator, actions, themeStore, history)
                }
            }
            }
            }
        }
        if (container == null || session == null) return@application
        val actions = session.actions
        val theme by session.themeStore.settings.collectAsState()
        val mini by actions.miniPlayerOpen.collectAsState()
        LaunchedEffect(mini) { Telemetry.feature("mini_player", mini) }
        if (mini && container.player != null) {
            val miniTheme = dev.echodesktop.app.ui.withCoverColours(theme, container)
            val closeMini: () -> Unit = {
                actions.miniPlayerOpen.value = false
                // Closing the mini player while the main window is hidden is like closing the main window.
                if (!windowVisible) {
                    if (!keepInTray) quit() else if (stopOnClose) container.player.pause()
                }
            }
            val showMain: () -> Unit = {
                windowVisible = true
                windowState.isMinimized = false
                raiseMain++
                actions.miniPlayerOpen.value = false
            }
            val noLyrics = remember { container.player.state.map { it.noLyrics }.distinctUntilChanged() }.collectAsState(container.player.state.value.noLyrics).value
            // The strip closes during a radio station and comes back, if it was open, with the next song.
            val wantedStrip = { !container.player.state.value.noLyrics && (container.settings.app.getBoolean(KEY_MINI_LYRICS) ?: false) }
            val miniWindows = remember {
                val lyrics = wantedStrip()
                val size = dev.echodesktop.app.ui.player.miniPlayerSize(lyrics)
                dev.echodesktop.app.ui.player.MiniPlayerWindows(
                    dev.echodesktop.app.ui.player.MiniPlayerWindow(
                        lyrics, androidx.compose.ui.window.WindowState(position = miniPlayerPosition(size), size = size),
                    ),
                )
            }
            LaunchedEffect(noLyrics) { miniWindows.show(wantedStrip()) }
            val miniLyrics = miniWindows.current.lyrics
            androidx.compose.runtime.DisposableEffect(miniLyrics) {
                Telemetry.feature("mini_player_lyrics", miniLyrics)
                onDispose { Telemetry.feature("mini_player_lyrics", false) }
            }
            val pane = dev.echodesktop.app.ui.player.miniPaneColor(dev.echodesktop.app.ui.colorScheme(miniTheme, isSystemInDarkTheme()))
            // A window cannot switch transparency once shown: another one takes over when the lyrics strip opens or closes.
            dev.echodesktop.app.ui.player.MiniPlayerWindowHost(
                miniWindows,
                title = "${AppInfo.NAME} — " + dev.echodesktop.app.i18n.tr("mini player"),
                icon = appIcon,
                pane = pane,
                onClose = closeMini,
            ) { miniWindow ->
                EchoTheme(miniTheme, isSystemInDarkTheme()) {
                    val edge = dev.echodesktop.app.ui.player.miniEdgeColor(androidx.compose.material3.MaterialTheme.colorScheme)
                    if (!miniWindow.lyrics) LaunchedEffect(edge) { dev.echodesktop.app.ui.WindowsTitleBar.roundFrameless(window, edge) }
                    val lyricsSources by container.extensions.lyrics.collectAsState()
                    val lyrics = if (miniWindow.lyrics) {
                        dev.echodesktop.app.ui.player.rememberTrackLyrics(
                            container.player, lyricsSources, remember { dev.echodesktop.app.ui.localLyricsAudio(container) },
                            remember { dev.echodesktop.app.ui.keepLyricsFor(container) },
                        )
                    } else {
                        null
                    }
                    val volume by container.audio.volume.collectAsState()
                    MiniPlayer(
                        container.player, theme.showsCover, container.events.errors,
                        lyrics = lyrics,
                        onToggleLyrics = {
                            if (miniWindows.toggle()) container.settings.app.putBoolean(KEY_MINI_LYRICS, miniWindows.current.lyrics)
                        },
                        // The home page, whatever was left open there; a double click on the track opens its player.
                        onShowMainWindow = {
                            actions.nowPlayingOpen.value = false
                            session.navigator.root(Screen.Home)
                            showMain()
                        },
                        onOpenNowPlaying = {
                            actions.nowPlayingOpen.value = true
                            showMain()
                        },
                        volume = volume,
                        onVolume = container.audio::setVolume,
                        onClose = closeMini,
                    )
                }
            }
        }
    }
}

/** Bottom-right corner of the work area (above the taskbar), with a small margin. */
private fun miniPlayerPosition(size: DpSize): androidx.compose.ui.window.WindowPosition = runCatching {
    // AWT bounds are in scaled (logical) units, the same as dp on Windows.
    val area = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val margin = 16
    androidx.compose.ui.window.WindowPosition(
        (area.x + area.width - size.width.value - margin).dp,
        (area.y + area.height - size.height.value - margin).dp,
    )
}.getOrDefault(androidx.compose.ui.window.WindowPosition.PlatformDefault)

/** Frames of the turning taskbar icon, drawn once on first playback, off the UI thread. */
/** Start-up timings in the log, measured from the process start (the launcher, not the JVM). */
internal object StartupTimer {
    val launched: Long = ProcessHandle.current().info().startInstant().map { it.toEpochMilli() }
        .orElse(System.currentTimeMillis())

    private val waiting = mutableListOf<Triple<String, String, Long>>()
    private var log: org.slf4j.Logger? = null

    fun sinceLaunch(): Long = System.currentTimeMillis() - launched

    /** A step of the start-up, in the log and in the debug telemetry (kept until both are ready). */
    @Synchronized
    fun step(label: String, name: String) {
        waiting += Triple(label, name, sinceLaunch())
        flush()
    }

    @Synchronized
    fun reportTo(logger: org.slf4j.Logger) {
        log = logger
        flush()
    }

    private fun flush() {
        val logger = log ?: return
        waiting.forEach { (label, name, ms) ->
            logger.info("Startup: {} {} ms after launch", label, ms)
            AppTelemetry.startupStep(name, ms)
        }
        waiting.clear()
    }
}

/** Escape, once no menu or dialog above the page wants it. */
@androidx.compose.runtime.Composable
private fun EscapeKey(enabled: Boolean, back: () -> Unit) = androidx.navigationevent.compose.NavigationBackHandler(
    androidx.navigationevent.compose.rememberNavigationEventState(androidx.navigationevent.NavigationEventInfo.None),
    isBackEnabled = enabled, onBackCompleted = back,
)

private object TaskbarVinyl {
    const val STEP = 15f
    const val TICK_MS = 75L
    @Volatile private var cache: List<List<java.awt.Image>>? = null

    suspend fun frames(): List<List<java.awt.Image>> = cache ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        (0 until (360 / STEP).toInt()).map { i -> VinylArt.SIZES.map { VinylArt.frame(it, i * STEP) } }
    }.also { cache = it }
}

/**
 * The Windows look of Java's own components. Echo draws everything itself: only the login window and
 * the "could not start" message have such components, so it is loaded for them and not at each launch,
 * where it took about 0.2 s before the window.
 */
internal object SystemLook {
    private const val SKIKO_SWITCH = "skiko.rendering.laf.global"
    private const val PICTURE_CACHE = "skiko.gpu.resourceCacheLimit"

    fun skipAtStart() {
        if (System.getProperty(SKIKO_SWITCH) == null) System.setProperty(SKIKO_SWITCH, "false")
        // Shapes that change while they move each leave a picture in this cache; at its usual size, 256 MB, they fill it.
        if (System.getProperty(PICTURE_CACHE) == null) System.setProperty(PICTURE_CACHE, "${96L shl 20}")
    }

    fun use() {
        runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    }
}

/** The application icon, made once for each choice ([StartupWarmUp] does it ahead of the window). */
internal object AppIcon {
    private const val SIDE = 128
    private var made: BitmapPainter? = null
    private var madeFor: ChosenIcon? = null

    /** Null when it cannot be made; tried again the next time, since the notification area has no icon without it. */
    @Synchronized
    fun painter(chosen: ChosenIcon? = ChosenIcon.state.value): BitmapPainter? = made.takeIf { chosen === madeFor }
        ?: runCatching { BitmapPainter(chosen?.picture(SIDE)?.toComposeImageBitmap() ?: picture(dev.echodesktop.app.ui.m3.Look.material3)) }
            .onFailure { LoggerFactory.getLogger(AppIcon::class.java).warn("The icon of Echo was not made", it) }
            .getOrNull().also { made = it; madeFor = chosen }

    /** Without the drawing of Compose, which only works once its first window is being made. */
    internal fun picture(material3: Boolean): androidx.compose.ui.graphics.ImageBitmap =
        if (material3) {
            FlowerArt.frame(SIDE, 0f).toComposeImageBitmap()
        } else {
            AppInfo::class.java.getResourceAsStream("/echo.png")!!.use {
                // Not with ImageIO, which looks for its plug-ins first.
                org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()
            }
        }
}

/** Machine facts useful to troubleshoot (no user data): memory, CPUs, screens and scaling, locale. */
private fun logEnvironment(log: org.slf4j.Logger) = runCatching {
    val rt = Runtime.getRuntime()
    log.info("CPUs {}, max heap {} MB, locale {}, time zone {}", rt.availableProcessors(), rt.maxMemory() / 1_048_576,
        java.util.Locale.getDefault(), java.time.ZoneId.systemDefault())
    if (!java.awt.GraphicsEnvironment.isHeadless()) {
        // First, as in StartupWarmUp: some versions of Java lock for good when two threads take the two in another order.
        java.awt.Toolkit.getDefaultToolkit()
        java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.forEachIndexed { i, d ->
            val mode = d.displayMode
            val scale = d.defaultConfiguration.defaultTransform.scaleX
            log.info("Screen {}: {}x{} @ {} Hz, scale {}%", i, mode.width, mode.height, mode.refreshRate, (scale * 100).toInt())
        }
    }
    log.info("Rendering API: {}", System.getProperty("skiko.renderApi") ?: "default")
}.onFailure { log.debug("Environment details unavailable", it) }
