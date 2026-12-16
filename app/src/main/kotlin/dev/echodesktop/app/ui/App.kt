package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.components.loginTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.components.Cover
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
import kotlin.math.abs

const val KEY_DYNAMIC_PLAYER = "dynamic_player"
const val KEY_APP_COLOR_FROM_COVER = "player_app_color"
const val KEY_ANIMATIONS = "animations"
const val KEY_SHOW_VIDEO = "show_video"

/** Horizontal trackpad swipe distance (in scroll units) that triggers "back". */
private const val SWIPE_BACK_THRESHOLD = 12f

/** Root of the user interface. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun App(container: AppContainer, navigator: Navigator, actions: AppActions, themeStore: ThemeStore, searchHistory: SearchHistory) {
    val snackbar = remember { SnackbarHostState() }
    val current by container.extensions.current.collectAsState()
    val musicList by container.extensions.music.collectAsState()
    val lyricsList by container.extensions.lyrics.collectAsState()
    val volume by container.audio.volume.collectAsState()
    var showQueue by remember { mutableStateOf(false) }
    var swipe by remember { mutableFloatStateOf(0f) }
    val playerState = container.player?.state?.collectAsState()
    val currentTrackId = playerState?.value?.current?.track?.id

    LaunchedEffect(Unit) {
        container.events.messages.collect { snackbar.showSnackbar(tr(it.message), duration = SnackbarDuration.Short) }
    }
    LaunchedEffect(Unit) {
        container.events.errors.collect { e ->
            // Every error shown to the user is also logged (messages only, never credentials).
            org.slf4j.LoggerFactory.getLogger("dev.echodesktop.app.ui.Errors").warn("Error shown to the user", e)
            val login = loginTarget(e)
            val result = snackbar.showSnackbar(
                tr(friendlyTitle(e)) + ": " + dev.echodesktop.app.ui.components.errorText(e).take(200),
                actionLabel = if (login != null) tr("Log in") else null,
                withDismissAction = true, duration = SnackbarDuration.Long,
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed && login != null) {
                navigator.open(Screen.Login(login.type, login.id))
            }
        }
    }

    DialogHost(container, actions)
    val nowPlaying by actions.nowPlayingOpen.collectAsState()
    val theme by themeStore.settings.collectAsState()
    val settingsVersion by container.settings.app.changes.collectAsState()
    val dynamicPlayer = remember(settingsVersion) { container.settings.app.getBoolean(KEY_DYNAMIC_PLAYER) ?: true }
    val openArtist = {
        container.player?.state?.value?.let { s ->
            val artist = (s.loadedTrack ?: s.current?.track)?.artists?.firstOrNull()
            if (artist != null && s.current != null) {
                actions.nowPlayingOpen.value = false
                navigator.open(Screen.Media(s.current!!.extensionId, artist))
            }
        }
        Unit
    }
    if (nowPlaying && container.player != null) {
        NowPlaying(
            container.player, theme, dynamicPlayer, androidx.compose.foundation.isSystemInDarkTheme(),
            sidePanel = { QueuePanel(container.player, lyrics = { LyricsView(container.player, lyricsList) }, onClose = { actions.nowPlayingOpen.value = false }) },
            onClose = { actions.nowPlayingOpen.value = false },
            onOpenArtist = openArtist,
            showVideo = remember(settingsVersion) { container.settings.app.getBoolean(KEY_SHOW_VIDEO) ?: false },
        )
        return
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            container.player?.let { p ->
                PlayerBar(p, volume, container.audio::setVolume, onToggleQueue = { showQueue = !showQueue }, onOpenArtist = openArtist,
                    onOpenNowPlaying = { actions.nowPlayingOpen.value = true },
                    onMiniPlayer = { actions.miniPlayerOpen.value = !actions.miniPlayerOpen.value })
            }
        },
    ) { padding ->
        Row(
            Modifier.fillMaxSize().padding(padding)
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
            NavigationRail(header = {
                IconButton(enabled = navigator.canGoBack, onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back (Alt+Left)")) }
            }) {
                RailItem(navigator, Screen.Home, tr("Home"), Icons.Default.Home)
                RailItem(navigator, Screen.Search, tr("Search"), Icons.Default.Search)
                RailItem(navigator, Screen.Library, tr("Library"), Icons.Default.Star)
                RailItem(navigator, Screen.Downloads, tr("Downloads"), Icons.Default.Done)
                RailItem(navigator, Screen.Extensions, tr("Extensions"), Icons.Default.Build)
                RailItem(navigator, Screen.Settings, tr("Settings"), Icons.Default.Settings)
            }
            VerticalDivider()
            Column(Modifier.weight(1f).fillMaxHeight()) {
                ExtensionSwitcher(current, musicList, onSelect = { container.extensions.select(it) })
                Box(Modifier.weight(1f)) {
                    val prefs = remember(settingsVersion) { UiPrefs.read(container.settings.app) }
                    if (prefs.backgroundGradient) {
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), Color.Transparent), endY = 600f)))
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalUiPrefs provides prefs,
                        dev.echodesktop.app.ui.components.LocalLoginHandler provides { m -> navigator.open(Screen.Login(m.type, m.id)) },
                    ) {
                    if (prefs.animations) {
                        // Pages slide in from the right when opened and from the left when going back.
                        AnimatedContent(
                            targetState = navigator.current to navigator.depth,
                            transitionSpec = {
                                val forward = targetState.second >= initialState.second
                                val dir = if (forward) 1 else -1
                                (slideInHorizontally(tween(220)) { w -> dir * w / 8 } + fadeIn(tween(220)))
                                    .togetherWith(slideOutHorizontally(tween(180)) { w -> -dir * w / 8 } + fadeOut(tween(180)))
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
            if (showQueue && container.player != null) {
                VerticalDivider()
                Box(Modifier.width(380.dp).fillMaxHeight()) {
                    QueuePanel(container.player, lyrics = { LyricsView(container.player, lyricsList) }, onClose = { showQueue = false })
                }
            }
        }
    }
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
    val history by searchHistory.items.collectAsState()
    when (screen) {
        Screen.Extensions -> ExtensionsScreen(container, navigator)
        Screen.Settings -> SettingsScreen(container, themeStore)
        Screen.Downloads -> DownloadsScreen(container)
        is Screen.ExtensionDetails -> ExtensionDetailsScreen(container, navigator, screen.type, screen.id)
        is Screen.Login -> LoginScreen(container, screen.type, screen.id)
        else -> {
            if (current == null) return NoExtension { navigator.root(Screen.Extensions) }
            when (screen) {
                Screen.Home -> HomeScreen(current, actions, currentTrackId)
                Screen.Library -> LibraryScreen(current, actions, currentTrackId)
                Screen.Search -> SearchScreen(current, actions, currentTrackId, history, searchHistory::add)
                is Screen.FeedPage -> FeedPageScreen(screen.extensionId, screen.title, screen.feed, actions, currentTrackId)
                is Screen.Media -> {
                    val ext = container.extensions.music.value.find { it.id == screen.extensionId } ?: current
                    MediaScreen(ext, screen.item, actions, currentTrackId)
                }
            }
        }
    }
}

@Composable
private fun RailItem(navigator: Navigator, screen: Screen, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    NavigationRailItem(
        selected = navigator.top == screen,
        onClick = { navigator.root(screen) },
        icon = { Icon(icon, label) },
        label = { Text(label) },
    )
}

@Composable
private fun ExtensionSwitcher(current: MusicExtension?, list: List<MusicExtension>, onSelect: (MusicExtension) -> Unit) {
    if (list.size <= 1 && current != null) return
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        TextButton(onClick = { open = true }) {
            current?.let { Cover(it.metadata.icon, 24.dp, circle = true) }
            Text("  " + (current?.name ?: tr("Choose an extension")), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            list.forEach { ext ->
                DropdownMenuItem(text = { Text(ext.name) }, leadingIcon = { Cover(ext.metadata.icon, 24.dp, circle = true) }, onClick = { open = false; onSelect(ext) })
            }
        }
    }
}
