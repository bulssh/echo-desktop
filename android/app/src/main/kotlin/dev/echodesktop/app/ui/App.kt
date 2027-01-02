package dev.echodesktop.app.ui

import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.viewinterop.AndroidView
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.echodesktop.app.logging.LogFile
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.BottomSheet
import dev.echodesktop.app.ui.components.IconMenuItem
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.LocalAvailability
import dev.echodesktop.app.ui.components.LocalLoginHandler
import dev.echodesktop.app.ui.components.LocalSignedIn
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.SheetEntry
import dev.echodesktop.app.ui.components.CoverSpin
import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.m3.MorphButton
import dev.echodesktop.app.ui.m3.ServiceBadge
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.app.ui.player.LyricsView
import dev.echodesktop.app.ui.player.MiniBar
import dev.echodesktop.app.ui.player.Palette
import dev.echodesktop.app.ui.player.PhonePlayer
import dev.echodesktop.app.ui.screens.KEY_SHAPED_COVER
import dev.echodesktop.app.ui.screens.LibraryTabs
import dev.echodesktop.app.ui.screens.LocalOpenExtensions
import dev.echodesktop.app.ui.screens.PhoneSettings
import dev.echodesktop.app.ui.screens.SettingsPage
import dev.echodesktop.app.ui.screens.SimpleEqualizer
import dev.echodesktop.app.web.AndroidBrowser
import dev.echodesktop.core.playback.PlayerController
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
    LaunchedEffect(prefs.developerMode) { LogFile.detailed = prefs.developerMode }
    val signedIn by container.users.currentUsers.collectAsState(emptyMap())
    CompositionLocalProvider(
        LocalSongSearch provides songSearch,
        LocalStationActions provides stations,
        LocalUiPrefs provides prefs,
        LocalAvailability provides rememberAvailability(container),
        LocalLoginHandler provides { m -> navigator.open(Screen.Login(m.type, m.id)) },
        LocalSignedIn provides { m -> signedIn[m.type to m.id] != null },
    ) {
        ShowReports(container, navigator) { actions.fullScreen.value = false; actions.nowPlayingOpen.value = false }
        DialogHost(container, actions)
        Frame(container, navigator, actions, themeStore, searchHistory)
    }
}

/** What the bars of the frame need to know. */
private class FrameState(val glass: Glass, val scroll: PageScroll, val style: TopBarStyle, val floating: () -> Float)

/** How far each page has scrolled: the bars become bubbles as soon as something passes under them. */
private class PageScroll(private val key: () -> Any, private val moved: () -> Unit) : NestedScrollConnection {
    private val offsets = mutableStateMapOf<Any, Float>()
    val under: Boolean get() = (offsets[key()] ?: 0f) > 8f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f || available.y > 0f) {
            val at = key()
            // Something is left of the gesture: the top is reached.
            offsets[at] = if (available.y > 0.5f) 0f else ((offsets[at] ?: 0f) - consumed.y).coerceAtLeast(0f)
        }
        if (consumed != Offset.Zero) moved()
        return Offset.Zero
    }
}

private val HEADER = 64.dp
private val SEARCH = 64.dp
private val TABS = 72.dp
private val MINI = 72.dp

@Composable
private fun Frame(container: AppContainer, navigator: Navigator, actions: AppActions, themeStore: ThemeStore, searchHistory: SearchHistory) {
    val prefs = LocalUiPrefs.current
    val colors = MaterialTheme.colorScheme
    val current by container.extensions.current.collectAsState()
    val musicList by container.extensions.music.collectAsState()
    val settingsVersion by container.settings.app.changes.collectAsState()
    val style = remember(settingsVersion) { TopBarStyle.read(container.settings.app) }
    val playerState = container.player?.state?.collectAsState()?.value
    val paused = container.player?.engineState?.let { flow ->
        remember(flow) { flow.map { it.isPaused }.distinctUntilChanged() }.collectAsState(flow.value.isPaused).value
    }
    val playing = playerState?.current != null && paused == false
    LaunchedEffect(playing, EnergySaver.active) { CoverSpin.setPlaying(playing && !EnergySaver.active) }
    val playerOpen by actions.nowPlayingOpen.collectAsState()
    val currentTrackId = playerState?.current?.track?.id

    val inSettings = navigator.current == Screen.Settings && PhoneSettings.open
    val back = { if (inSettings) PhoneSettings.open = false else if (!navigator.back()) navigator.root(Screen.Home) }
    BackHandler(inSettings || navigator.canGoBack || navigator.top != Screen.Home, back)

    val glass = rememberGlass()
    val scroll = remember(glass, navigator) {
        PageScroll({ if (navigator.current == Screen.Settings) Triple(Screen.Settings, PhoneSettings.open, SettingsPage.current) else navigator.current }, glass::moved)
    }
    val floating = animateFloatAsState(if (scroll.under) 1f else 0f, if (EnergySaver.active) snap() else Springs.default())
    val frame = remember(glass, scroll, style) { FrameState(glass, scroll, style) { floating.value } }

    val player = remember { MutableTransitionState(false) }
    player.targetState = playerOpen && container.player != null
    // The page under the open player would be drawn again, blurred bars included, at each movement of the lyrics.
    val covered by remember { derivedStateOf { player.isIdle && player.currentState } }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.surface)) {
        val wide = maxWidth >= WIDE
        val density = LocalDensity.current
        val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
        val nav = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
        val keyboard = with(density) { WindowInsets.ime.getBottom(this).toDp() }
        val searching = navigator.current == Screen.Search
        val hasMini = playerState?.current != null && container.player != null
        val bars = nav + (if (wide) 8.dp else TABS) + if (hasMini) MINI else 0.dp
        val room = PageRoom(top + HEADER + if (searching) SEARCH else 0.dp, maxOf(bars, keyboard))
        Row(Modifier.fillMaxSize().drawWithContent { if (!covered) drawContent() }.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            if (wide) SideTabs(navigator, Modifier.statusBarsPadding().navigationBarsPadding())
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.fillMaxSize().nestedScroll(scroll).behind(glass, colors.surface).consumeWindowInsets(WindowInsets.safeDrawing)) {
                    CompositionLocalProvider(
                        LocalPageRoom provides room, LocalContentColor provides colors.onSurface,
                        LocalOpenExtensions provides { navigator.open(Screen.Extensions) },
                    ) {
                        Pages(prefs.animations, navigator) { screen ->
                            LibraryTabs(navigator, screen, onNewPlaylist = null) { Page(screen, container, navigator, actions, themeStore, searchHistory, current, currentTrackId) }
                        }
                    }
                }
                Header(container, navigator, current, musicList, frame, top, if (navigator.canGoBack || inSettings) back else null)
                val mini: (@Composable () -> Unit)? = if (hasMini) ({ MiniBar(container.player!!) { actions.nowPlayingOpen.value = true } }) else null
                if (keyboard <= nav) BottomBar(navigator, frame, nav, wide, mini, Modifier.align(Alignment.BottomCenter))
            }
        }
        NotificationToast(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp))
        AnimatedVisibility(
            player,
            enter = if (EnergySaver.active) EnterTransition.None else slideInVertically(Springs.offset()) { it } + fadeIn(Springs.effectsF()),
            exit = if (EnergySaver.active) ExitTransition.None else slideOutVertically(Springs.offset()) { it } + fadeOut(Springs.effectsF()),
        ) { container.player?.let { Player(it, container, navigator, actions) } }
        SignInPage()
    }
}

/** The player starts from the grey of the application, in the dark theme, then takes the colours of the cover. */
@Composable
private fun Player(player: PlayerController, container: AppContainer, navigator: Navigator, actions: AppActions) {
    val lyricsList by container.extensions.lyrics.collectAsState()
    val localAudio = remember(container) { localLyricsAudio(container) }
    val keepLyrics = remember(container) { keepLyricsFor(container) }
    val settingsVersion by container.settings.app.changes.collectAsState()
    val showVideo = remember(settingsVersion) { container.settings.app.getBoolean(KEY_SHOW_VIDEO) ?: false }
    val shapedCover = remember(settingsVersion) { container.settings.app.getBoolean(KEY_SHAPED_COVER) ?: true }
    val adapts = remember(settingsVersion) { container.settings.app.getBoolean(KEY_DYNAMIC_PLAYER) ?: true }
    val state by player.state.collectAsState()
    val cover = state.shown?.shownCover()
    var accent by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(cover, adapts) { accent = if (adapts && cover != null) Palette.dominant(cover)?.takeIf { it != Palette.Neutral } else null }
    val effects by container.audio.effects.collectAsState()
    val songSearch = LocalSongSearch.current
    val close = { actions.fullScreen.value = false; actions.nowPlayingOpen.value = false }
    val openArtist = {
        val now = player.state.value
        now.onAir?.let { song -> songSearch?.run?.invoke(song.query) }
        val artist = (now.loadedTrack ?: now.current?.track)?.artists?.firstOrNull()
        val item = now.current
        if (artist != null && item != null) { close(); navigator.open(Screen.Media(item.extensionId, artist)) }
    }
    BackHandler(onBack = close)
    EchoTheme(ThemeSettings(ThemeMode.Dark, accent ?: NeutralSeed), systemDark = true) {
        PhonePlayer(
            player, lyrics = { picker -> LyricsView(player, lyricsList, localAudio, keepLyrics, picker) },
            effects = {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).toggleable(effects.equalizerEnabled, role = Role.Switch) { container.audio.setEffects(effects.copy(equalizerEnabled = it)) }
                            .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("Equalizer"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(effects.equalizerEnabled, onCheckedChange = null)
                    }
                    // Whoever moves a band wants to hear it: it turns the equalizer on.
                    SimpleEqualizer(effects) { container.audio.setEffects(it.copy(equalizerEnabled = true)) }
                    MorphButton({ SettingsPage.current = SettingsPage.Effects; PhoneSettings.open = true; close(); navigator.open(Screen.Settings) }, tr("Audio effects"), Modifier.fillMaxWidth(), tooltip = false) {
                        Text(tr("All the effects"), style = MaterialTheme.typography.titleSmall)
                    }
                }
            },
            backdrop = cover.takeIf { accent != null }, showVideo, shapedCover, onClose = close, onOpenArtist = openArtist,
            entries = { item ->
                // The first ones play what is already playing.
                val done = container.isDownloaded(item.track.id)
                actions.actionsFor(item.extensionId, state.loadedTrack?.takeIf { item.uid == state.current?.uid } ?: item.track).drop(4).filterNot { done && it.icon == LineIcons.Download }.map { action ->
                    IconMenuItem(action.label, action.icon, action.destructive, action.liveLabel) {
                        val page = navigator.current
                        action.run()
                        if (navigator.current != page) close()
                    }
                }
            },
        )
    }
}

private fun AppContainer.isDownloaded(id: String): Boolean =
    downloads.tasks.value.any { it.context.track.id == id && it.status == dev.echodesktop.core.downloads.DownloadTask.Status.Completed }

/** The source or the way back, then what every page offers. At rest nothing is drawn behind them. */
@Composable
private fun Header(container: AppContainer, navigator: Navigator, current: MusicExtension?, sources: List<MusicExtension>, frame: FrameState, top: Dp, onBack: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val style = frame.style
    @Composable
    fun Modifier.bubble(of: TopBarStyle): Modifier = if (style == of) glass(frame.glass, RoundedCornerShape(28.dp), colors.surfaceContainer, clear = 0.8f, visible = frame.floating) else this
    Box(Modifier.fillMaxWidth()) {
        if (style == TopBarStyle.Fade) Box(
            Modifier.fillMaxWidth().height(top + HEADER + 24.dp).graphicsLayer { alpha = frame.floating().coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(0f to colors.surface.copy(alpha = 0.96f), 0.6f to colors.surface.copy(alpha = 0.8f), 1f to colors.surface.copy(alpha = 0f))),
        )
        // The clock of the phone stays readable over what passes under it.
        else Box(
            Modifier.fillMaxWidth().height(top + 12.dp).graphicsLayer { alpha = frame.floating().coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(0f to colors.surface, 0.68f to colors.surface, 1f to colors.surface.copy(alpha = 0f))),
        )
        Column(Modifier.fillMaxWidth().padding(top = top)) {
            Row(
                Modifier.fillMaxWidth().height(HEADER).padding(horizontal = 12.dp, vertical = 4.dp).bubble(TopBarStyle.Capsule).padding(horizontal = 0.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Row(Modifier.bubble(TopBarStyle.Two).bubble(TopBarStyle.Each).height(56.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (onBack != null) RoundButton(LineIcons.Left, tr("Back"), size = 48.dp, iconSize = 24.dp, onClick = onBack)
                        else SourceButton(container, current, sources, navigator)
                    }
                }
                Row(Modifier.bubble(TopBarStyle.Two).height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (style == TopBarStyle.Each) 6.dp else 0.dp)) {
                    val one = @Composable { button: @Composable () -> Unit -> Box(Modifier.size(48.dp).bubble(TopBarStyle.Each), contentAlignment = Alignment.Center) { button() } }
                    one { RoundButton(LineIcons.Clock, tr("History"), size = 48.dp, iconSize = 24.dp) { navigator.open(Screen.History) } }
                    one { NotificationBell() }
                    one { RoundButton(LineIcons.Settings, tr("Settings"), size = 48.dp, iconSize = 24.dp) { PhoneSettings.open = false; navigator.open(Screen.Settings) } }
                }
            }
            if (navigator.current == Screen.Search) SearchField(navigator, current, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp))
        }
    }
}

/** The service that the pages come from; a touch offers the other ones, its account and the extensions. */
@Composable
private fun SourceButton(container: AppContainer, current: MusicExtension?, sources: List<MusicExtension>, navigator: Navigator) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = tr("Music source"), role = Role.Button) { open = true }.padding(start = 2.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (current != null) ServiceBadge(current.name, current.id, 36.dp)
        Text(current?.name ?: tr("Choose an extension"), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(LineIcons.Down, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
    if (open) BottomSheet({ open = false }) {
        Text(tr("Music source"), Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
        sources.forEach { source ->
            val chosen = source.id == current?.id
            Row(
                Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(24.dp)).background(if (chosen) colors.secondaryContainer else Color.Transparent)
                    .selectable(chosen, role = Role.RadioButton) { open = false; container.extensions.select(source) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ServiceBadge(source.name, source.id, 44.dp)
                Text(source.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = if (chosen) colors.onSecondaryContainer else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (chosen) Icon(LineIcons.Check, null, Modifier.size(24.dp), tint = colors.onSecondaryContainer)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (current != null) SheetEntry(IconMenuItem(tr("Log in"), LineIcons.User) { open = false; navigator.open(Screen.Login(current.metadata.type, current.id)) })
        SheetEntry(IconMenuItem(tr("Manage extensions"), LineIcons.Puzzle) { open = false; navigator.open(Screen.Extensions) })
    }
}

private class Tab(val screen: Screen, val label: String, val icon: ImageVector, val filled: ImageVector, val holds: Set<Screen> = setOf(screen))

@Composable
private fun rememberTabs() = remember {
    listOf(
        Tab(Screen.Home, "Home", LineIcons.Home, LineIcons.symbol("m3-home")),
        Tab(Screen.Search, "Search", LineIcons.Search, LineIcons.symbol("m3-search")),
        Tab(Screen.Library, "Library", LineIcons.Library, LineIcons.symbol("m3-library"), LIBRARY_PAGES),
    )
}

private fun Navigator.choose(tab: Tab) = root(tab.screen)

/** A bar over the whole width at rest, one floating pill while the page scrolls. With [wide], the destinations are elsewhere. */
@Composable
private fun BottomBar(navigator: Navigator, frame: FrameState, nav: Dp, wide: Boolean, mini: (@Composable () -> Unit)?, modifier: Modifier) {
    if (wide && mini == null) return
    val colors = MaterialTheme.colorScheme
    val t = if (wide) 1f else frame.floating().coerceIn(0f, 1f)
    val shape = lerp(28.dp, 34.dp, t).let { r -> RoundedCornerShape(r, r, 34.dp * t, 34.dp * t) }
    Column(
        modifier.padding(horizontal = 12.dp * t).padding(bottom = (nav + 6.dp) * t).widthIn(max = 640.dp).fillMaxWidth()
            .glass(frame.glass, shape, colors.surfaceContainer, clear = 0.58f)
            // Nothing passes through it to the page.
            .pointerInput(Unit) { detectTapGestures { } }.padding(bottom = nav * (1f - t)),
    ) {
        if (mini != null) Box(Modifier.padding(horizontal = 6.dp).padding(top = 6.dp, bottom = if (wide) 6.dp else 0.dp)) { mini() }
        if (!wide) Row(Modifier.fillMaxWidth().height(lerp(TABS, 60.dp, t)).padding(horizontal = 8.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            rememberTabs().forEach { tab ->
                // Floating, the chosen tab has its name beside its icon: it needs more room than the others.
                val room by animateFloatAsState(if (navigator.top in tab.holds) 1f + 0.9f * t else 1f, Springs.effectsF())
                TabButton(tab, navigator, t, Modifier.weight(room))
            }
        }
    }
}

@Composable
private fun TabButton(tab: Tab, navigator: Navigator, floating: Float, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val selected = navigator.top in tab.holds
    val label = tr(tab.label)
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(28.dp)).selectable(selected, role = Role.Tab) { navigator.choose(tab) }.semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        val back by animateColorAsState(if (selected) colors.secondaryContainer else colors.secondaryContainer.copy(alpha = 0f), Springs.effects())
        Row(
            Modifier.height(lerp(32.dp, 44.dp, floating)).widthIn(min = 60.dp).clip(RoundedCornerShape(22.dp)).background(back).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(if (selected) tab.filled else tab.icon, null, Modifier.size(24.dp), tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant)
            AnimatedVisibility(selected && floating > 0.5f) {
                Text(label, Modifier.padding(start = 8.dp).clearAndSetSemantics { }, style = MaterialTheme.typography.labelLarge, color = colors.onSecondaryContainer, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        if (floating < 0.95f) Text(
            label, Modifier.height(20.dp * (1f - floating)).padding(top = 3.dp * (1f - floating)).graphicsLayer { alpha = 1f - floating }.clearAndSetSemantics { },
            style = MaterialTheme.typography.labelMedium, color = if (selected) colors.onSurface else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The same destinations at the side of a phone held sideways. */
@Composable
private fun SideTabs(navigator: Navigator, modifier: Modifier) = Column(modifier.width(84.dp).fillMaxHeight().selectableGroup(), verticalArrangement = Arrangement.Center) {
    rememberTabs().forEach { tab -> TabButton(tab, navigator, 0f, Modifier.fillMaxWidth().height(TABS)) }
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
