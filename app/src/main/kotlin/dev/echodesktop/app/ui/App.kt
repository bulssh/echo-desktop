package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.screens.LibraryTabs
import androidx.compose.ui.graphics.Brush
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.app.ui.components.loginTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.components.friendlyTitle
import dev.echodesktop.app.ui.player.LyricsView
import dev.echodesktop.app.ui.player.NowPlaying
import dev.echodesktop.app.ui.player.PlayerBar
import dev.echodesktop.app.ui.player.QueuePanel
import dev.echodesktop.app.ui.screens.ExtensionDetailsScreen
import dev.echodesktop.app.ui.screens.ExtensionsScreen
import dev.echodesktop.app.ui.screens.FeedPageScreen
import dev.echodesktop.app.ui.screens.HomeScreen
import dev.echodesktop.app.ui.screens.LibraryScreen
import dev.echodesktop.app.ui.screens.LoginScreen
import dev.echodesktop.app.ui.screens.MediaScreen
import dev.echodesktop.app.ui.screens.NoExtension
import dev.echodesktop.app.ui.screens.SearchScreen
import dev.echodesktop.app.ui.screens.SettingsScreen
import dev.echodesktop.app.ui.screens.DownloadsScreen
import dev.brahmkshatriya.echo.common.clients.PlaylistEditClient
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.app.ui.player.SidePanelTab
import kotlin.math.abs

const val KEY_DYNAMIC_PLAYER = "dynamic_player"
const val KEY_APP_COLOR_FROM_COVER = "player_app_color"
const val KEY_ANIMATIONS = "animations"
const val KEY_SHOW_VIDEO = "show_video"

/** Horizontal trackpad swipe distance (in scroll units) that triggers "back". */
private const val SWIPE_BACK_THRESHOLD = 12f

/** Audio file on this computer for a track (local file or finished download), whose saved .lrc lyrics work offline. */
fun localLyricsAudio(container: AppContainer): (extensionId: String, trackId: String) -> java.io.File? =
    { extensionId: String, trackId: String ->
        if (extensionId == dev.echodesktop.app.builtin.OfflineExtension.ID) java.io.File(trackId)
        // Same lookup as playback, so the lyrics always belong to the file being played.
        else container.player?.let { player ->
            // The whole track when it is the one playing: in Unified, only the track tells its service.
            val track = player.state.value.current?.track?.takeIf { it.id == trackId } ?: dev.brahmkshatriya.echo.common.models.Track(trackId, "")
            player.downloadedFile(extensionId, track)
        }
    }

/** Lyrics are saved only next to files the app downloaded, never in the user's own music folders. */
fun keepLyricsFor(container: AppContainer): (java.io.File) -> Boolean = { file ->
    runCatching { file.canonicalPath.startsWith(container.paths.downloads.canonicalPath + java.io.File.separator) }.getOrDefault(false)
}

/** Root of the user interface. */
@Composable
fun App(container: AppContainer, navigator: Navigator, actions: AppActions, themeStore: ThemeStore, searchHistory: SearchHistory) {
    val sources by container.extensions.music.collectAsState()
    val songSearch by androidx.compose.runtime.produceState<SongSearch?>(null, sources) { value = actions.songSearch() }
    // The home page of the source has the field that searches all its stations.
    val stations = remember(actions, navigator) {
        StationActions(actions) { source ->
            container.extensions.music.value.firstOrNull { it.id == source }?.let(container.extensions::select)
            actions.nowPlayingOpen.value = false
            navigator.root(Screen.Home)
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSongSearch provides songSearch, LocalStationActions provides stations) {
        MainWindow(container, navigator, actions, themeStore, searchHistory)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun MainWindow(container: AppContainer, navigator: Navigator, actions: AppActions, themeStore: ThemeStore, searchHistory: SearchHistory) {
    val songSearch = LocalSongSearch.current
    val current by container.extensions.current.collectAsState()
    val musicList by container.extensions.music.collectAsState()
    val lyricsList by container.extensions.lyrics.collectAsState()
    val localLyricsAudio = remember(container) { dev.echodesktop.app.ui.localLyricsAudio(container) }
    val keepLyrics = remember(container) { keepLyricsFor(container) }
    val volume by container.audio.volume.collectAsState()
    val effects by container.audio.effects.collectAsState()
    var showQueue by remember { mutableStateOf(false) }
    var panelTab by remember { mutableStateOf(SidePanelTab.Queue) }
    val effectsShortcut = remember(navigator) { EffectsShortcut(navigator) }
    var swipe by remember { mutableFloatStateOf(0f) }
    val playerState = container.player?.state?.collectAsState()
    val station = playerState?.value?.isStation == true
    // In Material 3 the whole panel belongs to the station, whatever the tab left open for songs.
    val shownTab = if (station && Look.material3) SidePanelTab.Queue else panelTab.shownFor(playerState?.value?.noLyrics == true)
    val currentTrackId = playerState?.value?.current?.track?.id

    LaunchedEffect(Unit) {
        container.events.messages.collect { NotificationCenter.post(false, dev.echodesktop.app.i18n.I18n.message(it.message), "") }
    }
    LaunchedEffect(Unit) {
        container.events.errors.collect { e ->
            // Every error shown to the user is also logged (messages only, never credentials).
            org.slf4j.LoggerFactory.getLogger("dev.echodesktop.app.ui.Errors").warn("Error shown to the user", e)
            Telemetry.event("error.reported") { error = e }
            val login = loginTarget(e)
            // Errors go to the notification centre (top right): a short toast, then the full detail under the bell.
            NotificationCenter.post(
                true, tr(friendlyTitle(e)),
                dev.echodesktop.app.ui.components.errorText(e).take(300) + "\n\n" + NotificationCenter.describe(e),
                action = login?.let { l -> tr("Log in") to { navigator.open(Screen.Login(l.type, l.id)); Unit } },
            )
        }
    }

    DialogHost(container, actions)
    val downloadTasks by container.downloads.tasks.collectAsState()
    val availability = remember(downloadTasks) {
        val done = downloadTasks.filter { it.status == dev.echodesktop.core.downloads.DownloadTask.Status.Completed }
        dev.echodesktop.app.ui.components.Availability(
            done.map { it.context.track.id }.toSet(),
            done.mapNotNull { it.context.context?.id }.toSet(),
        )
    }
    // Playlists of the current source for the sidebar; reloaded after each dialog (new playlist, edits).
    val openDialog by actions.dialog.collectAsState()
    var sidebarPlaylists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var sidebarReload by remember { mutableStateOf(0) }
    LaunchedEffect(current?.id, openDialog == null, sidebarReload) {
        val ext = current
        if (ext == null) {
            sidebarPlaylists = emptyList()
            return@LaunchedEffect
        }
        if (openDialog != null) return@LaunchedEffect
        sidebarPlaylists = ext.getIf<PlaylistEditClient, List<Pair<Playlist, Boolean>>> { listEditablePlaylists(null) }
            .getOrNull()?.map { it.first }.orEmpty()
    }
    val ownFavourites = dev.echodesktop.app.ui.screens.rememberOwnFavourites(current?.id, actions)?.tracks.orEmpty()
    val nowPlaying by actions.nowPlayingOpen.collectAsState()
    val theme by themeStore.settings.collectAsState()
    val settingsVersion by container.settings.app.changes.collectAsState()
    val waveLook = remember(settingsVersion) { dev.echodesktop.app.ui.components.WaveLook.read(container.settings.app) }
    val dynamicPlayer = remember(settingsVersion) { container.settings.app.getBoolean(KEY_DYNAMIC_PLAYER) ?: true }
    val openArtist = {
        container.player?.state?.value?.let { s ->
            // A radio has no page for its artists: the song on air is looked for instead.
            s.onAir?.let { song -> songSearch?.run?.invoke(song.query) }
            val artist = (s.loadedTrack ?: s.current?.track)?.artists?.firstOrNull()
            if (artist != null && s.current != null) {
                actions.nowPlayingOpen.value = false
                navigator.open(Screen.Media(s.current!!.extensionId, artist))
            }
        }
        Unit
    }
    LaunchedEffect(nowPlaying, showQueue, effects.visualizer) {
        Telemetry.feature("now_playing", nowPlaying)
        Telemetry.feature("queue_panel", showQueue && !nowPlaying)
        Telemetry.feature("visualizer", effects.visualizer)
    }
    if (nowPlaying && container.player != null) {
        NowPlaying(
            container.player, dynamicPlayer,
            lyrics = { picker -> LyricsView(container.player, lyricsList, localLyricsAudio, keepLyrics, picker) },
            fullScreen = actions.fullScreen.collectAsState().value,
            onFullScreen = { actions.fullScreen.value = it },
            onClose = { actions.nowPlayingOpen.value = false },
            onOpenArtist = openArtist,
            showVideo = remember(settingsVersion) { container.settings.app.getBoolean(KEY_SHOW_VIDEO) ?: false },
            shapedCover = remember(settingsVersion) { container.settings.app.getBoolean(dev.echodesktop.app.ui.screens.KEY_SHAPED_COVER) ?: true },
        )
        return
    }
    val shownTrack = playerState?.value?.shown
    val prefs = remember(settingsVersion) { UiPrefs.read(container.settings.app) }
    Box(Modifier.fillMaxSize()) {
    WindowBackdrop(theme, shownTrack?.shownCover(), prefs.backgroundGradient)
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        bottomBar = {
            container.player?.let { p ->
                PlayerBar(p, volume, container.audio::setVolume, onToggleQueue = { showQueue = !showQueue }, onOpenArtist = openArtist,
                    onOpenNowPlaying = { actions.nowPlayingOpen.value = true },
                    onMiniPlayer = { actions.miniPlayerOpen.value = !actions.miniPlayerOpen.value },
                    onDownload = playerState?.value?.current?.takeIf { it.extensionId != dev.echodesktop.app.builtin.OfflineExtension.ID }?.let { item ->
                        { actions.download(item.extensionId, item.track) }
                    },
                    downloaded = currentTrackId != null && availability.isLocal(currentTrackId, false),
                    panel = shownTab.takeIf { showQueue },
                    onPanel = { tab -> showQueue = !(showQueue && shownTab == tab); panelTab = tab },
                    effectsOpen = effectsShortcut.isOpen, onEffects = effectsShortcut::toggle,
                )
            }
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        // Narrow windows: icon-only sidebar, and the queue floats over the page instead of squeezing it.
        // Very narrow windows: the sidebar becomes a drawer opened from the top bar's menu button.
        // Material 3 keeps the names out of the way until asked; without room for them they open over the page.
        val canExpand = maxWidth >= 1000.dp
        val compactSidebar = if (Look.material3) !(canExpand && remember(settingsVersion) { container.settings.app.getBoolean(KEY_RAIL_EXPANDED) ?: false }) else !canExpand
        val queueOverlay = maxWidth < 1180.dp
        val sidebarDrawer = maxWidth < SIDEBAR_DRAWER_WIDTH
        var drawerOpen by remember { mutableStateOf(false) }
        LaunchedEffect(navigator.current, sidebarDrawer) { drawerOpen = false }
        // Only "paused": the full engine state changes with the position during playback.
        val enginePaused = container.player?.engineState?.let { flow ->
            remember(flow) { flow.map { it.isPaused }.distinctUntilChanged() }.collectAsState(flow.value.isPaused).value
        }
        val sidebar: @Composable (Boolean, Modifier) -> Unit = { compact, sidebarModifier ->
            Sidebar(
                navigator, current, musicList, onSelect = { container.extensions.select(it); drawerOpen = false },
                onExpand = {
                    if (drawerOpen) drawerOpen = false
                    else if (canExpand) container.settings.app.putBoolean(KEY_RAIL_EXPANDED, compactSidebar)
                    else drawerOpen = true
                },
                modifier = sidebarModifier, compact = compact, spinning = playerState?.value?.current != null && enginePaused == false,
                playlists = sidebarPlaylists, developerMode = prefs.developerMode,
                waveform = if (effects.visualizer && container.player != null && playerState?.value?.current != null) {
                    {
                        dev.echodesktop.app.ui.components.Waveform(
                            container.player::level, playing = enginePaused == false, color = LocalAccent.current,
                            modifier = Modifier.fillMaxWidth().height(34.dp), bars = 48, look = waveLook,
                            cover = if (waveLook.colors == dev.echodesktop.app.ui.components.WaveColors.Cover) playerState.value.current?.track?.cover else null,
                        )
                    }
                } else null,
                onOpenPlaylist = { p -> current?.let { navigator.open(Screen.Media(it.id, p)) } },
                playlistMenu = { p -> current?.let { ext -> actions.playlistMenu(ext.id, p) { sidebarReload++ } }.orEmpty() },
                favourites = ownFavourites,
                onPlayFavourite = { i -> current?.let { actions.playTracks(it.id, ownFavourites, i, null) } },
                favouriteMenu = { t -> current?.let { actions.actionsFor(it.id, t) }.orEmpty() },
                onNewPlaylist = current?.takeIf { actions.client(it.id) is PlaylistEditClient }?.let { ext ->
                    { actions.dialog.value = DialogRequest.CreatePlaylist(ext.id) }
                },
            )
        }
        Row(
            Modifier.fillMaxSize()
                .onPointerEvent(PointerEventType.Press) { e ->
                    // Mouse "back" and "forward" side buttons.
                    if (e.buttons.isBackPressed) navigator.back()
                    if (e.buttons.isForwardPressed) navigator.forward()
                }
                .onPointerEvent(PointerEventType.Scroll) { e ->
                    // Two-finger horizontal swipe on a trackpad goes back / forward.
                    val c = e.changes.firstOrNull() ?: return@onPointerEvent
                    if (c.isConsumed) return@onPointerEvent
                    val dx = c.scrollDelta.x
                    val dy = c.scrollDelta.y
                    if (abs(dx) > abs(dy) * 2) {
                        swipe += dx
                        when {
                            swipe < -SWIPE_BACK_THRESHOLD -> { navigator.back(); swipe = 0f }
                            swipe > SWIPE_BACK_THRESHOLD -> { navigator.forward(); swipe = 0f }
                        }
                    } else if (abs(dy) > 0f) swipe = 0f
                },
        ) {
            if (!sidebarDrawer) {
                sidebar(compactSidebar, Modifier)
            }
            // Neither the sidebar, the top bar nor the page has a background of its own.
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val signedIn by container.users.currentUsers.collectAsState(emptyMap())
                TopBar(
                    navigator, current, onRefresh = actions::refresh,
                    onMenu = if (sidebarDrawer) ({ drawerOpen = true }) else null,
                    status = {
                        if (prefs.resourceMonitor) {
                            dev.echodesktop.app.ui.components.ResourceMonitor(
                                engineDetails = { container.player?.engineDiagnostics().orEmpty() },
                                engineRate = { container.player?.engineNetworkRate() },
                                cacheDir = container.paths.cache, logsDir = container.paths.logs,
                            )
                        }
                        if (dev.echodesktop.app.energy.EnergySaver.active) {
                            dev.echodesktop.app.ui.components.EcoBadge { navigator.root(Screen.Settings) }
                        }
                    },
                ) {
                    NotificationBell()
                    AccountBadge(container, current, navigator)
                }
                Box(Modifier.weight(1f).then(if (Look.material3) pagePane(start = if (sidebarDrawer) 12.dp else 0.dp) else Modifier)) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalUiPrefs provides prefs,
                        dev.echodesktop.app.ui.components.LocalAvailability provides availability,
                        dev.echodesktop.app.ui.components.LocalLoginHandler provides { m -> navigator.open(Screen.Login(m.type, m.id)) },
                        dev.echodesktop.app.ui.components.LocalSignedIn provides { m -> signedIn[m.type to m.id] != null },
                    ) {
                    if (prefs.animations) {
                        // Pages slide in from the right when opened and from the left when going back.
                        // In energy saver mode the page simply switches (same composition, so the
                        // open page keeps its state when the mode changes).
                        AnimatedContent(
                            targetState = navigator.current to navigator.depth,
                            transitionSpec = {
                                if (dev.echodesktop.app.energy.EnergySaver.active) {
                                    androidx.compose.animation.EnterTransition.None.togetherWith(androidx.compose.animation.ExitTransition.None)
                                } else {
                                    val forward = targetState.second >= initialState.second
                                    val dir = if (forward) 1 else -1
                                    if (Look.material3) {
                                        return@AnimatedContent (slideInHorizontally(Springs.offset()) { w -> dir * w / 12 } + fadeIn(Springs.effectsF()))
                                            .togetherWith(androidx.compose.animation.slideOutHorizontally(Springs.offset()) { w -> -dir * w / 24 } + fadeOut(Springs.effectsF()))
                                    }
                                    // Short and decelerating: the new page is there at once and settles in place.
                                    (slideInHorizontally(tween(170, easing = LinearOutSlowInEasing)) { w -> dir * w / 28 } + fadeIn(tween(120)))
                                        .togetherWith(fadeOut(tween(70)))
                                }
                            },
                            contentKey = { it.first },
                        ) { (screen, _) ->
                            Content(screen, container, navigator, actions, themeStore, searchHistory, current, currentTrackId)
                        }
                    } else {
                        Content(navigator.current, container, navigator, actions, themeStore, searchHistory, current, currentTrackId)
                    }
                    }
                }
            }
            if (showQueue && container.player != null && !queueOverlay) {
                Box(Modifier.width(340.dp).fillMaxHeight().then(if (Look.material3) Modifier.padding(top = 12.dp).then(pagePane()) else Modifier)) {
                    QueuePanel(container.player, panelTab, { panelTab = it }, lyrics = { LyricsView(container.player, lyricsList, localLyricsAudio, keepLyrics) }, onClose = { showQueue = false })
                }
            }
        }
        StyleOffer(container.settings.app, { actions.restart() }, Modifier.align(Alignment.TopCenter).padding(top = 66.dp))
        NotificationToast(Modifier.align(Alignment.TopEnd).padding(top = 70.dp, end = 20.dp))
        if ((sidebarDrawer || Look.material3 && !canExpand) && drawerOpen) {
            // Drawer over the page; a click beside it (or opening a page) closes it.
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                    .clickable(interactionSource = null, indication = null) { drawerOpen = false },
            )
            // Opaque, so the page does not show through the drawer.
            sidebar(false, Modifier.align(Alignment.TopStart).then(
                if (Look.material3) Modifier.clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                else Modifier.shadow(18.dp).background(MaterialTheme.colorScheme.surface),
            ))
        }
        if (showQueue && container.player != null && queueOverlay) {
            Box(
                Modifier.align(Alignment.TopEnd).width(340.dp.coerceAtMost(maxWidth * 0.9f)).fillMaxHeight().then(
                        if (Look.material3) pagePane().border(1.dp, MaterialTheme.colorScheme.outlineVariant, PageShape)
                        else Modifier.shadow(18.dp).background(MaterialTheme.colorScheme.surface),
                    ),
            ) {
                QueuePanel(container.player, panelTab, { panelTab = it }, lyrics = { LyricsView(container.player, lyricsList, localLyricsAudio, keepLyrics) }, onClose = { showQueue = false })
            }
        }
        }
    }
    }
}

/** Rounded pane of the Material 3 look, on the colour of the window. */
@Composable
private fun pagePane(start: androidx.compose.ui.unit.Dp = 0.dp): Modifier =
    Modifier.padding(start = start, end = 12.dp).clip(PageShape).background(MaterialTheme.colorScheme.surface)

private const val KEY_RAIL_EXPANDED = "rail_expanded"

/** Behind the whole window: the blurred cover, or the plain background of the dark theme with a light sheen at the top. */
@Composable
private fun WindowBackdrop(theme: ThemeSettings, cover: dev.brahmkshatriya.echo.common.models.ImageHolder?, gradient: Boolean) {
    if (theme.showsCover) return CoverBackdrop(cover, gradient)
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().background(colors.background).then(
            if (gradient) Modifier.background(Brush.verticalGradient(listOf(colors.pane, Color.Transparent), endY = 700f)) else Modifier,
        ),
    )
}

@Composable
private fun Content(
    screen: Screen,
    container: AppContainer,
    navigator: Navigator,
    actions: AppActions,
    themeStore: ThemeStore,
    searchHistory: SearchHistory,
    current: MusicExtension?,
    currentTrackId: String?,
) {
    if (Look.material3) return LibraryTabs(navigator, screen) { Page(screen, container, navigator, actions, themeStore, searchHistory, current, currentTrackId) }
    Page(screen, container, navigator, actions, themeStore, searchHistory, current, currentTrackId)
}

@Composable
private fun Page(
    screen: Screen,
    container: AppContainer,
    navigator: Navigator,
    actions: AppActions,
    themeStore: ThemeStore,
    searchHistory: SearchHistory,
    current: MusicExtension?,
    currentTrackId: String?,
) {
    when (screen) {
        Screen.Extensions -> ExtensionsScreen(container, navigator, actions)
        Screen.Settings -> SettingsScreen(container, themeStore, onRestart = actions.restart) { navigator.root(Screen.Diagnostics) }
        Screen.Diagnostics -> Telemetry.backend?.let { dev.echodesktop.app.ui.screens.DiagnosticsScreen(it.console) }
        Screen.Downloads -> DownloadsScreen(container) { navigator.root(Screen.Offline) }
        Screen.Offline -> dev.echodesktop.app.ui.screens.OfflineScreen(container, actions) { navigator.root(Screen.Downloads) }
        Screen.History -> dev.echodesktop.app.ui.screens.HistoryScreen(container, actions, currentTrackId)
        is Screen.ExtensionDetails -> ExtensionDetailsScreen(container, navigator, actions, screen.type, screen.id)
        is Screen.Login -> LoginScreen(container, screen.type, screen.id)
        else -> {
            if (current == null) return NoExtension { navigator.root(Screen.Extensions) }
            when (screen) {
                Screen.Home -> HomeScreen(current, actions, currentTrackId, container.player)
                Screen.Library -> LibraryScreen(current, actions, currentTrackId)
                Screen.Search -> SearchScreen(current, actions, currentTrackId, searchHistory, searchHistory::add)
                is Screen.FeedPage -> FeedPageScreen(screen.extensionId, screen.title, screen.feed, actions, currentTrackId,
                    sourceName = container.extensions.music.value.find { it.id == screen.extensionId }?.name)
                is Screen.Media -> {
                    val ext = container.extensions.music.value.find { it.id == screen.extensionId } ?: current
                    MediaScreen(ext, screen.item, actions, currentTrackId)
                }
            }
        }
    }
}

/** Below this width the sidebar leaves the window and opens as a drawer from the top bar. */
private val SIDEBAR_DRAWER_WIDTH = 640.dp
