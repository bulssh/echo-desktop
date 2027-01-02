package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.screens.LibraryTabs
import dev.echodesktop.core.telemetry.Telemetry
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import dev.echodesktop.app.ui.player.LyricsView
import dev.echodesktop.app.ui.player.NowPlaying
import dev.echodesktop.app.ui.player.PlayerBar
import dev.echodesktop.app.ui.player.QueuePanel
import dev.brahmkshatriya.echo.common.clients.PlaylistEditClient
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.app.ui.player.SidePanelTab
import kotlin.math.abs

/** Horizontal trackpad swipe distance (in scroll units) that triggers "back". */
private const val SWIPE_BACK_THRESHOLD = 12f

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
    androidx.compose.runtime.CompositionLocalProvider(LocalSongSearch provides songSearch, LocalStationActions provides stations, dev.echodesktop.app.ui.player.LocalStationCaptions provides container.stationCaptions) {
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
    val shownTab = if (station) SidePanelTab.Queue else panelTab.shownFor(playerState?.value?.noLyrics == true)
    val currentTrackId = playerState?.value?.current?.track?.id

    ShowReports(container, navigator)
    DialogHost(container, actions)
    val availability = rememberAvailability(container)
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
    LaunchedEffect(nowPlaying, showQueue) {
        Telemetry.feature("now_playing", nowPlaying)
        Telemetry.feature("queue_panel", showQueue && !nowPlaying)
    }
    if (nowPlaying && container.player != null) {
        NowPlaying(
            container.player,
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
    val prefs = remember(settingsVersion) { UiPrefs.read(container.settings.app) }
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer))
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        bottomBar = {
            container.player?.let { p ->
                PlayerBar(p, volume, container.audio::setVolume, onOpenArtist = openArtist,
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
        val compactSidebar = !(canExpand && remember(settingsVersion) { container.settings.app.getBoolean(KEY_RAIL_EXPANDED) ?: false })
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
                    navigator, current,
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
                Box(Modifier.weight(1f).then(pagePane(start = if (sidebarDrawer) 12.dp else 0.dp))) {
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
                                    return@AnimatedContent (slideInHorizontally(Springs.offset()) { w -> dir * w / 12 } + fadeIn(Springs.effectsF()))
                                        .togetherWith(androidx.compose.animation.slideOutHorizontally(Springs.offset()) { w -> -dir * w / 24 } + fadeOut(Springs.effectsF()))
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
                Box(Modifier.width(340.dp).fillMaxHeight().padding(top = 12.dp).then(pagePane())) {
                    QueuePanel(container.player, panelTab, { panelTab = it }, lyrics = { LyricsView(container.player, lyricsList, localLyricsAudio, keepLyrics) }, onClose = { showQueue = false })
                }
            }
        }
        NotificationToast(Modifier.align(Alignment.TopEnd).padding(top = 70.dp, end = 20.dp))
        if ((sidebarDrawer || !canExpand) && drawerOpen) {
            // Drawer over the page; a click beside it (or opening a page) closes it.
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                    .clickable(interactionSource = null, indication = null) { drawerOpen = false },
            )
            // Opaque, so the page does not show through the drawer.
            sidebar(false, Modifier.align(Alignment.TopStart).then(
                Modifier.clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ))
        }
        if (showQueue && container.player != null && queueOverlay) {
            Box(
                Modifier.align(Alignment.TopEnd).width(340.dp.coerceAtMost(maxWidth * 0.9f)).fillMaxHeight().then(
                        pagePane().border(1.dp, MaterialTheme.colorScheme.outlineVariant, PageShape),
                    ),
            ) {
                QueuePanel(container.player, panelTab, { panelTab = it }, lyrics = { LyricsView(container.player, lyricsList, localLyricsAudio, keepLyrics) }, onClose = { showQueue = false })
            }
        }
        }
    }
    }
}

/** Rounded pane, on the colour of the window. */
@Composable
private fun pagePane(start: androidx.compose.ui.unit.Dp = 0.dp): Modifier =
    Modifier.padding(start = start, end = 12.dp).clip(PageShape).background(MaterialTheme.colorScheme.surface)

private const val KEY_RAIL_EXPANDED = "rail_expanded"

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
    val newPlaylist = current?.takeIf { actions.client(it.id) is PlaylistEditClient }?.let { { actions.dialog.value = DialogRequest.CreatePlaylist(it.id) } }
    LibraryTabs(navigator, screen, newPlaylist) {
        Page(screen, container, navigator, actions, themeStore, searchHistory, current, currentTrackId) { Diagnostics() }
    }
}

@Composable
private fun Diagnostics() = Telemetry.backend?.let { dev.echodesktop.app.ui.screens.DiagnosticsScreen(it.console) } ?: Unit

/** Below this width the sidebar leaves the window and opens as a drawer from the top bar. */
private val SIDEBAR_DRAWER_WIDTH = 640.dp
