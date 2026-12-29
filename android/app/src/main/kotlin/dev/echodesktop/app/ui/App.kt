package dev.echodesktop.app.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.LocalAvailability
import dev.echodesktop.app.ui.components.LocalLoginHandler
import dev.echodesktop.app.ui.components.LocalSignedIn
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.VinylSpin
import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.app.ui.player.LyricsView
import dev.echodesktop.app.ui.player.MiniBar
import dev.echodesktop.app.ui.player.NowPlaying
import dev.echodesktop.app.ui.player.PhonePlayer
import dev.echodesktop.app.ui.screens.KEY_SHAPED_COVER
import dev.echodesktop.app.ui.screens.LibraryTabs
import dev.echodesktop.app.web.AndroidBrowser
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** From this width (tablet, phone held sideways) the destinations stand in a column and the player has two panes. */
private val WIDE = 640.dp

/** Root of the interface on a phone: the pages are the ones of the desktop, their frame is not. */
@Composable
fun App(container: AppContainer, navigator: Navigator, actions: AppActions, themeStore: ThemeStore, searchHistory: SearchHistory) {
    val sources by container.extensions.music.collectAsState()
    val songSearch by produceState<SongSearch?>(null, sources) { value = actions.songSearch() }
    val stations = remember(actions, navigator) {
        StationActions(actions) { source ->
            container.extensions.music.value.firstOrNull { it.id == source }?.let(container.extensions::select)
            actions.nowPlayingOpen.value = false
            navigator.root(Screen.Home)
        }
    }
    val settingsVersion by container.settings.app.changes.collectAsState()
    val prefs = remember(settingsVersion) { UiPrefs.read(container.settings.app) }
    val signedIn by container.users.currentUsers.collectAsState(emptyMap())
    CompositionLocalProvider(
        LocalSongSearch provides songSearch,
        LocalStationActions provides stations,
        LocalUiPrefs provides prefs,
        LocalAvailability provides rememberAvailability(container),
        LocalLoginHandler provides { m -> navigator.open(Screen.Login(m.type, m.id)) },
        LocalSignedIn provides { m -> signedIn[m.type to m.id] != null },
    ) {
        ShowReports(container, navigator)
        DialogHost(container, actions)
        Frame(container, navigator, actions, themeStore, searchHistory)
    }
}

@Composable
private fun Frame(container: AppContainer, navigator: Navigator, actions: AppActions, themeStore: ThemeStore, searchHistory: SearchHistory) {
    val prefs = LocalUiPrefs.current
    val colors = MaterialTheme.colorScheme
    val current by container.extensions.current.collectAsState()
    val musicList by container.extensions.music.collectAsState()
    val theme by themeStore.settings.collectAsState()
    val playerState = container.player?.state?.collectAsState()?.value
    val paused = container.player?.engineState?.let { flow ->
        remember(flow) { flow.map { it.isPaused }.distinctUntilChanged() }.collectAsState(flow.value.isPaused).value
    }
    val playing = playerState?.current != null && paused == false
    LaunchedEffect(playing, EnergySaver.active) { VinylSpin.setPlaying(playing && !EnergySaver.active) }
    val playerOpen by actions.nowPlayingOpen.collectAsState()
    val currentTrackId = playerState?.current?.track?.id

    BackHandler(navigator.canGoBack || navigator.top != Screen.Home) { if (!navigator.back()) navigator.root(Screen.Home) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WIDE
        if (theme.showsCover) CoverBackdrop(playerState?.shown?.shownCover(), prefs.backgroundGradient)
        else Box(Modifier.fillMaxSize().background(if (Look.material3) colors.surfaceContainer else colors.background))
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
            if (wide) NavigationColumn(
                navigator, current, musicList, container.extensions::select, Modifier.statusBarsPadding().navigationBarsPadding(), expanded = false, playing = playing, developerMode = false,
                playlists = emptyList(), onOpenPlaylist = {}, onNewPlaylist = null, playlistMenu = { emptyList() }, onExpand = { navigator.root(Screen.Library) },
                favourites = emptyList(), onPlayFavourite = {}, favouriteMenu = { emptyList() },
            )
            Column(Modifier.weight(1f)) {
                TopRow(container, navigator, current, musicList, wide)
                Box(
                    Modifier.weight(1f).fillMaxWidth().then(
                        if (Look.material3) Modifier.padding(end = if (wide) 12.dp else 0.dp).clip(if (wide) RoundedCornerShape(28.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(colors.surface)
                        else Modifier,
                    ).consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).imePadding(),
                ) {
                    Pages(prefs.animations, navigator) { screen ->
                        LibraryTabs(navigator, screen) { Page(screen, container, navigator, actions, themeStore, searchHistory, current, currentTrackId) }
                    }
                }
                Column(Modifier.fillMaxWidth().background(if (Look.material3 && !wide) colors.surface else Color.Transparent)) {
                    container.player?.let { player -> if (playerState?.current != null) MiniBar(player) { actions.nowPlayingOpen.value = true } }
                }
                if (wide) Spacer(Modifier.navigationBarsPadding()) else BottomBar(navigator)
            }
        }
        NotificationToast(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp))
        AnimatedVisibility(
            playerOpen && container.player != null,
            enter = if (EnergySaver.active) EnterTransition.None else slideInVertically(Springs.offset()) { it } + fadeIn(Springs.effectsF()),
            exit = if (EnergySaver.active) ExitTransition.None else slideOutVertically(Springs.offset()) { it } + fadeOut(Springs.effectsF()),
        ) { container.player?.let { Player(it, container, navigator, actions, wide) } }
        SignInPage()
    }
}

@Composable
private fun Player(player: dev.echodesktop.core.playback.PlayerController, container: AppContainer, navigator: Navigator, actions: AppActions, wide: Boolean) {
    val lyricsList by container.extensions.lyrics.collectAsState()
    val localAudio = remember(container) { localLyricsAudio(container) }
    val keepLyrics = remember(container) { keepLyricsFor(container) }
    val settingsVersion by container.settings.app.changes.collectAsState()
    val showVideo = remember(settingsVersion) { container.settings.app.getBoolean(KEY_SHOW_VIDEO) ?: false }
    val shapedCover = remember(settingsVersion) { container.settings.app.getBoolean(KEY_SHAPED_COVER) ?: true }
    val close = { actions.fullScreen.value = false; actions.nowPlayingOpen.value = false }
    val songSearch = LocalSongSearch.current
    val openArtist = {
        val state = player.state.value
        state.onAir?.let { song -> songSearch?.run?.invoke(song.query) }
        val artist = (state.loadedTrack ?: state.current?.track)?.artists?.firstOrNull()
        val item = state.current
        if (artist != null && item != null) { close(); navigator.open(Screen.Media(item.extensionId, artist)) }
    }
    BackHandler(onBack = close)
    // Nothing under the player may be touched through it.
    val base = Modifier.fillMaxSize().background(if (Look.material3) MaterialTheme.colorScheme.surfaceContainer else Tones.Background).clickable(null, null) {}
    if (wide) {
        val dynamic = remember(settingsVersion) { container.settings.app.getBoolean(KEY_DYNAMIC_PLAYER) ?: true }
        Box(base.windowInsetsPadding(WindowInsets.safeDrawing)) {
            NowPlaying(
                player, dynamic, { picker -> LyricsView(player, lyricsList, localAudio, keepLyrics, picker) }, actions.fullScreen.collectAsState().value, { actions.fullScreen.value = it },
                close, openArtist, showVideo, shapedCover,
            )
        }
        return
    }
    val effects = remember(navigator) { EffectsShortcut(navigator) }
    PhonePlayer(
        player, base, lyrics = { picker -> LyricsView(player, lyricsList, localAudio, keepLyrics, picker) }, showVideo, shapedCover, onClose = close, onOpenArtist = openArtist,
        onEffects = { close(); if (!effects.isOpen) effects.toggle() },
        onDownload = { item -> actions.download(item.extensionId, item.track) },
        downloaded = { id -> container.downloadedIds(id) },
    )
}

private fun AppContainer.downloadedIds(id: String): Boolean = downloads.tasks.value.any { it.track.id == id && it.status == dev.echodesktop.core.downloads.DownloadTask.Status.Completed }

/** The source, or the way back; then the search field when it is what the page is for. */
@Composable
private fun TopRow(container: AppContainer, navigator: Navigator, current: MusicExtension?, sources: List<MusicExtension>, wide: Boolean) {
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (navigator.canGoBack) RoundButton(LineIcons.Left, tr("Back"), size = 48.dp, iconSize = 24.dp) { navigator.back() }
                if (wide) SearchField(navigator, current, Modifier.weight(1f).padding(horizontal = 8.dp))
                else SourceBadge(current, sources, container.extensions::select, expanded = true)
            }
            RoundButton(LineIcons.Clock, tr("History"), size = 48.dp, iconSize = 24.dp) { navigator.open(Screen.History) }
            NotificationBell()
            AccountBadge(container, current, navigator)
            Spacer(Modifier.size(8.dp))
        }
        if (!wide && navigator.current == Screen.Search) SearchField(navigator, current, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
    }
}

private class Tab(val screen: Screen, val label: String, val icon: ImageVector, val filled: ImageVector, val holds: Set<Screen> = setOf(screen))

@Composable
private fun BottomBar(navigator: Navigator) {
    val colors = MaterialTheme.colorScheme
    val tabs = remember {
        listOf(
            Tab(Screen.Home, "Home", LineIcons.Home, LineIcons.symbol("m3-home")),
            Tab(Screen.Search, "Search", LineIcons.Search, LineIcons.symbol("m3-search")),
            Tab(Screen.Library, "Library", LineIcons.Library, LineIcons.symbol("m3-library"), LIBRARY_PAGES),
            Tab(Screen.Extensions, "Extensions", LineIcons.Puzzle, LineIcons.symbol("m3-extension")),
            Tab(Screen.Settings, "Settings", LineIcons.Settings, LineIcons.symbol("m3-settings")),
        )
    }
    NavigationBar(containerColor = if (Look.material3) colors.surfaceContainer else Color.Transparent) {
        tabs.forEach { tab ->
            val selected = navigator.top in tab.holds
            NavigationBarItem(
                selected, onClick = { navigator.root(tab.screen); if (tab.screen == Screen.Search) SearchModel.requestFocus() },
                icon = { Icon(if (selected) tab.filled else tab.icon, null, Modifier.size(24.dp)) },
                label = { Text(tr(tab.label), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.onSecondaryContainer, indicatorColor = colors.secondaryContainer, selectedTextColor = colors.onSurface,
                    unselectedIconColor = colors.onSurfaceVariant, unselectedTextColor = colors.onSurfaceVariant,
                ),
            )
        }
    }
}

/** Pages slide in from the right when opened, from the left when going back; in energy saver mode they simply switch. */
@Composable
private fun Pages(animations: Boolean, navigator: Navigator, page: @Composable (Screen) -> Unit) {
    AnimatedContent(
        navigator.current to navigator.depth,
        transitionSpec = {
            if (!animations || EnergySaver.active) return@AnimatedContent EnterTransition.None.togetherWith(ExitTransition.None)
            val side = if (targetState.second >= initialState.second) 1 else -1
            (slideInHorizontally(Springs.offset()) { side * it / 8 } + fadeIn(Springs.effectsF()))
                .togetherWith(slideOutHorizontally(Springs.offset()) { -side * it / 16 } + fadeOut(Springs.effectsF()))
        },
        contentKey = { it.first },
    ) { (screen, _) -> page(screen) }
}

/** Page of a service where an account signs in, over everything else. */
@Composable
private fun SignInPage() {
    val shown = AndroidBrowser.shown.collectAsState().value ?: return
    BackHandler { if (shown.view.canGoBack()) shown.view.goBack() else shown.close() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(LineIcons.Close, tr("Close"), size = 48.dp, iconSize = 24.dp, onClick = shown.close)
            Text(shown.title, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AndroidView({ shown.view.also { (it.parent as? ViewGroup)?.removeView(it) } }, Modifier.weight(1f).fillMaxWidth())
    }
}
