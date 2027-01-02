@file:Suppress("DEPRECATION")

package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.m3.frame
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Modifier
import dev.echodesktop.app.ui.player.LyricBreakLine
import dev.echodesktop.app.ui.player.LyricClock
import dev.echodesktop.app.ui.player.LyricInk
import dev.echodesktop.app.ui.player.MiniLyricLines
import dev.echodesktop.app.ui.player.drawWords
import dev.echodesktop.app.ui.player.lyricLight
import dev.echodesktop.app.ui.player.sungWords
import dev.echodesktop.app.ui.player.wordParts
import androidx.compose.ui.graphics.drawscope.withTransform
import dev.echodesktop.app.ui.player.QueuePanel
import dev.echodesktop.app.ui.player.MiniStrip
import dev.echodesktop.app.i18n.I18n
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.telemetry.AppTelemetry
import dev.echodesktop.app.ui.player.SidePanelTab
import dev.echodesktop.app.ui.player.SleepChoices
import dev.echodesktop.app.ui.player.StationTab
import dev.echodesktop.app.ui.player.stationTab
import dev.echodesktop.app.ui.player.fullPlayerTab
import dev.echodesktop.app.ui.screens.HeardHistory
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.playback.OnAirSong
import dev.echodesktop.core.security.KeyFileCipher
import org.jetbrains.skia.EncodedImageFormat
import dev.echodesktop.app.ui.m3.AppStyle
import androidx.compose.ui.graphics.drawscope.inset
import dev.echodesktop.app.ui.m3.FlowerArt
import dev.echodesktop.app.ui.m3.FlowerColours
import dev.echodesktop.app.ui.m3.FlowerLaunch
import dev.echodesktop.app.ui.m3.FlowerMotion
import dev.echodesktop.app.ui.m3.FlowerPose
import dev.echodesktop.app.ui.m3.FlowerShake
import dev.echodesktop.app.ui.m3.Look
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.core.lyrics.LrcFiles
import java.awt.image.BufferedImage
import dev.echodesktop.app.ui.screens.SettingsPage
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.io.File
import java.nio.file.Files

/**
 * Renders the real interface at many window sizes (very narrow, very low, small, ultra-wide…)
 * and saves one picture per screen and size, to check the layout without a Windows PC.
 * Run with `./gradlew :app:test --tests '*LayoutShotsTest*' -Pecho.layoutShots=<folder>`;
 * skipped in the normal test run. `-Pecho.style=material3` draws the other look, which is read once per process.
 */
@EnabledIfSystemProperty(named = "echo.layoutShots", matches = ".+")
class LayoutShotsTest {
    private val material3 = Look.material3

    private val sizes = if (material3) listOf(1280 to 800, 360 to 640, 800 to 560, 1920 to 1080, 600 to 345) else listOf(
        360 to 640, // very narrow
        480 to 360, // small
        640 to 420,
        800 to 560,
        1024 to 300, // very low
        1280 to 800, // default
        1920 to 1080,
        3440 to 1440, // ultra-wide
        700 to 1400, // portrait
        600 to 345, // below the minimum (window snapping tools can go there)
    )

    /** Sizes at which the queue and the details of the full player are drawn too. */
    private val tabSizes = setOf(1280 to 800, 480 to 360)

    private val screens = listOf(
        Screen.Home, Screen.Search, Screen.Library, Screen.Offline, Screen.Downloads,
        Screen.History, Screen.Extensions, Screen.Settings, Screen.Diagnostics,
    )

    @Test
    fun renderEverySize() {
        val out = File(System.getProperty("echo.layoutShots")).apply { mkdirs() }
        val root = Files.createTempDirectory("echo-layout").toFile()
        val music = File(root, "music").apply { mkdirs() }
        val paths = AppPaths(File(root, "data"), music).create()
        val files = sampleLibrary(music)
        AppTelemetry.install(paths, emptyList(), System.currentTimeMillis())
        val container = AppContainer(paths, KeyFileCipher(File(paths.settings, "data.key")), audioOutput = "null", moreExtensions = listOf(SampleRadio.source))
        AppTelemetry.connect(container)
        // With the technical tools: the fullest interface.
        container.settings.app.putBoolean(UiPrefs.KEY_DEVELOPER_MODE, true)
        // Same image loader as the application (Main.kt).
        dev.echodesktop.app.ImageCache.install(File(paths.cache, "images"), container.settings.app)
        dev.echodesktop.app.builtin.LocalCovers.install(File(paths.cache, "local-covers"))
        container.start(addExtensions = false)
        Thread.sleep(4_000)
        // The home page shows the sample library: its first shelf is laid out as tiles, with covers.
        container.extensions.select(container.extensions.music.value.first { it.id == dev.echodesktop.app.builtin.OfflineExtension.ID })
        // A queue of local files, so the player bar and the full-screen player have something to show.
        val offline = container.builtins.offline.value as dev.echodesktop.app.builtin.OfflineExtension
        val tracks = kotlinx.coroutines.runBlocking { offline.ensureScanned(force = true); files.mapNotNull { offline.trackForFile(it) } }
        container.player?.play(dev.echodesktop.app.builtin.OfflineExtension.ID, tracks)
        Thread.sleep(1_500)
        // Held at the third line of the lyrics: every picture shows the same moment.
        container.player?.pause()
        container.player?.seekTo(2_200)
        Thread.sleep(500)
        val navigator = Navigator()
        val actions = AppActions(container, navigator)
        val themeStore = ThemeStore(container.settings.app)
        val history = SearchHistory(container.settings.app)
        val failures = mutableListOf<String>()
        // The logo is drawn at rest, not at a random moment of its launch.
        FlowerLaunch.pending = false
        for ((w, h) in sizes) {
            for (screen in screens) {
                Snapshot.withMutableSnapshot { navigator.root(screen) }
                val name = "${w}x$h-${screen::class.simpleName ?: screen.toString()}"
                shot(out, name, w, h, failures) {
                    EchoTheme(themeStore.settings.value, true) { App(container, navigator, actions, themeStore, history) }
                }
            }
            if (container.player?.state?.value?.current != null) {
                Snapshot.withMutableSnapshot { actions.nowPlayingOpen.value = true }
                shot(out, "${w}x$h-NowPlaying", w, h, failures) {
                    EchoTheme(themeStore.settings.value, true) { App(container, navigator, actions, themeStore, history) }
                }
                if (w to h in tabSizes) for (tab in listOf(SidePanelTab.Queue, SidePanelTab.Info)) {
                    Snapshot.withMutableSnapshot { fullPlayerTab = tab }
                    shot(out, "${w}x$h-NowPlaying-$tab", w, h, failures) {
                        EchoTheme(themeStore.settings.value, true) { App(container, navigator, actions, themeStore, history) }
                    }
                }
                Snapshot.withMutableSnapshot { fullPlayerTab = SidePanelTab.Lyrics; actions.nowPlayingOpen.value = false }
            }
        }
        if (material3) coverShapes(out, tracks, themeStore, failures)
        if (material3) logoMoves(out, themeStore, failures)
        if (material3) material3Pages(out, container, navigator, failures) {
            EchoTheme(themeStore.settings.value, true) { App(container, navigator, actions, themeStore, history) }
        }
        otherThemes(out, container, themeStore, failures) { theme, screen ->
            Snapshot.withMutableSnapshot { navigator.root(screen) }
            EchoTheme(theme, true) { App(container, navigator, actions, themeStore, history) }
        }
        overThePages(out, tracks, actions, themeStore, failures) { theme, screen ->
            Snapshot.withMutableSnapshot { navigator.root(screen) }
            EchoTheme(theme, true) { App(container, navigator, actions, themeStore, history) }
        }
        instrumental(out, container, themeStore, failures)
        stations(out, container, navigator, actions, themeStore, failures) {
            EchoTheme(themeStore.settings.value, true) { App(container, navigator, actions, themeStore, history) }
        }
        val console = dev.echodesktop.core.telemetry.Telemetry.backend!!.console
        for (tab in dev.echodesktop.app.ui.screens.DiagnosticsTab.entries) {
            shot(out, "diagnostics-$tab", 1280, 800, failures) {
                EchoTheme(themeStore.settings.value, true) {
                    androidx.compose.material3.Surface { dev.echodesktop.app.ui.screens.DiagnosticsPage(console, tab) }
                }
            }
        }
        // Right to left (Arabic, Persian), long words (German), tall letters and joined ones (Sinhala, Sanskrit).
        for ((language, w) in (if (material3) listOf("ar", "de", "fr") else listOf("ar", "fa", "de", "si", "sa")).flatMap { listOf(it to 1280, it to 480) }) {
            val h = 800
            Snapshot.withMutableSnapshot { I18n.select(language) }
            for (screen in listOf(Screen.Home, Screen.Library, Screen.Settings)) {
                Snapshot.withMutableSnapshot { navigator.root(screen) }
                shot(out, "$language-${w}x$h-$screen", w, h, failures) {
                    EchoTheme(themeStore.settings.value, true) { App(container, navigator, actions, themeStore, history) }
                }
            }
        }
        Snapshot.withMutableSnapshot { I18n.select("system") }
        container.close()
        check(failures.isEmpty()) { "Layout rendering failed:\n" + failures.joinToString("\n") }
    }

    /** What only the Material 3 look has: pages of the settings, wide menu, side panel, another colour. */
    private fun material3Pages(out: File, container: AppContainer, navigator: Navigator, failures: MutableList<String>, app: @Composable () -> Unit) {
        val store = container.settings.app
        // A new installation: the notice that offers the other look.
        store.putString(Look.KEY, AppStyle.Material3.key)
        store.putBoolean(Look.KEY_OFFER, true)
        Snapshot.withMutableSnapshot { navigator.root(Screen.Home) }
        shot(out, "style-offer", 1280, 800, failures, app)
        shot(out, "style-offer-small", 480, 360, failures, app)
        store.putBoolean(Look.KEY_OFFER, false)
        Snapshot.withMutableSnapshot { navigator.root(Screen.Settings) }
        for (page in SettingsPage.entries) {
            Snapshot.withMutableSnapshot { SettingsPage.current = page }
            shot(out, "settings-$page", 1280, 1100, failures, app)
        }
        store.putString(Look.KEY, AppStyle.Light.key)
        Snapshot.withMutableSnapshot { SettingsPage.current = SettingsPage.Appearance }
        shot(out, "settings-restart", 1280, 800, failures, app)
        store.putBoolean("rail_expanded", true)
        Snapshot.withMutableSnapshot { navigator.root(Screen.Library) }
        shot(out, "menu-open", 1280, 800, failures, app)
        store.putBoolean("rail_expanded", false)
        iconSheet(File(out, "M3-icon.jpg"))
        container.player?.togglePlay()
        Thread.sleep(700)
        Snapshot.withMutableSnapshot { navigator.root(Screen.Home) }
        shot(out, "playing", 1280, 800, failures, app)
        container.player?.pause()
        container.player?.seekTo(2_200)
    }

    /** One cover of each kind, the shapes of a row and the music sources, in light and dark. */
    private fun coverShapes(out: File, tracks: List<Track>, store: ThemeStore, failures: MutableList<String>) {
        val covers = tracks.map { it.cover }
        // A playlist without a picture of its own, and the liked tracks.
        val plain = Playlist("plain", "Rock", isEditable = true, cover = null, subtitle = "12 tracks")
        dev.echodesktop.app.ui.components.PlaylistCovers.install(Files.createTempDirectory("echo-covers").toFile()) { _, _ -> tracks }
        if (kotlinx.coroutines.runBlocking { dev.echodesktop.app.ui.components.PlaylistCovers.prepare("test", plain) } == null) failures += "no cover made for a playlist"
        val items = listOfNotNull(
            plain,
            tracks.firstNotNullOfOrNull { it.album },
            Playlist("p", "Sunday", isEditable = false, cover = covers[2], subtitle = "41 tracks"),
            Playlist("q", "A playlist with a name far too long for its card", isEditable = false, cover = covers[3], subtitle = "80 tracks"),
            Radio("r", "Good vibes", cover = covers[5]),
            Artist("a", "Quartet", cover = covers[6]),
            Artist("b", "Aurora", cover = covers[0]),
        )
        for (mode in listOf(ThemeMode.Light, ThemeMode.Glass)) {
            store.setMode(mode)
            shot(out, "$mode-covers", 1300, 880, failures) {
                EchoTheme(store.settings.value, true) {
                    androidx.compose.material3.Surface { androidx.compose.foundation.layout.Column {
                        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                            items.forEach { dev.echodesktop.app.ui.components.MediaCard(it, {}, emptyList(), extensionId = "test") }
                        }
                        val row = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
                        for (kind in listOf(tracks.take(7), tracks.mapNotNull { it.album }.take(7))) androidx.compose.foundation.layout.Row(horizontalArrangement = row) {
                            kind.forEachIndexed { place, item -> dev.echodesktop.app.ui.components.MediaCard(item, {}, emptyList(), place = place) }
                        }
                        for (size in listOf(88.dp, 44.dp)) androidx.compose.foundation.layout.Row(horizontalArrangement = row) {
                            for (name in listOf("Spotify", "Deezer", "Youtube Music", "Radio Browser", "Unified", "Offline", "Jellyfin")) dev.echodesktop.app.ui.m3.ServiceBadge(name, "", size)
                        }
                    } }
                }
            }
        }
    }

    /** The taskbar icon at each size, in Echo's colours and in others, with the triangle then the note. */
    private fun iconSheet(file: File) {
        val sheet = BufferedImage(8 * 80, 3 * 80, BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        val green = FlowerColours(androidx.compose.ui.graphics.Color(0xFF4CD97B), androidx.compose.ui.graphics.Color(0xFF00210B))
        FlowerArt.SIZES.forEachIndexed { i, size ->
            g.drawImage(FlowerArt.frame(size, 0f), i * 80 + 8, 8, null)
            g.drawImage(FlowerArt.frame(size, 1f, green), i * 80 + 8, 168, null)
        }
        for (i in 0 until 8) g.drawImage(FlowerArt.frame(64, i / 7f), i * 80 + 8, 88, null)
        g.dispose()
        javax.imageio.ImageIO.write(sheet, "jpg", file)
    }

    /** The logo of the window: its launch, the click, the pointer, in the colours of two themes. */
    private fun logoMoves(out: File, store: ThemeStore, failures: MutableList<String>) {
        val rows = listOf(
            List(10) { FlowerMotion.launch(0.1f + it * 0.3f) to FlowerShake.None },
            List(10) { FlowerMotion.click(it * 0.05f) to FlowerShake.None },
            List(10) { FlowerPose.Rest to FlowerMotion.shake(it * 0.06f) },
        )
        for (mode in listOf(ThemeMode.Light, ThemeMode.Glass)) {
            store.setMode(mode)
            for ((name, accent) in listOf("echo" to store.settings.value.accent, "cover" to androidx.compose.ui.graphics.Color(0xFFC8503C))) {
                shot(out, "$mode-logo-$name", 800, 240, failures) {
                    EchoTheme(store.settings.value.copy(accent = accent), true) {
                        val colors = MaterialTheme.colorScheme
                        androidx.compose.material3.Surface {
                            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                rows.forEachIndexed { y, row ->
                                    row.forEachIndexed { x, (pose, shake) ->
                                        inset(x * 80f + 12, y * 80f + 12, (9 - x) * 80f + 12, (2 - y) * 80f + 12) {
                                            with(FlowerArt) { flower(FlowerColours(colors.primary, colors.onPrimary), pose, shake, x / 9f) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        store.setMode(ThemeMode.Glass)
    }

    /** Light and plain dark themes, side panel and mini player. */
    private fun otherThemes(
        out: File, container: AppContainer, store: ThemeStore, failures: MutableList<String>, app: @Composable (ThemeSettings, Screen) -> Unit,
    ) {
        val player = container.player ?: return
        for (mode in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            store.setMode(mode)
            for (screen in listOf(Screen.Home, Screen.Offline, Screen.Settings, Screen.Extensions)) {
                shot(out, "$mode-1280x800-$screen", 1280, 800, failures) { app(store.settings.value, screen) }
            }
        }
        for (mode in listOf(ThemeMode.Glass, ThemeMode.Light)) {
            store.setMode(mode)
            val theme = store.settings.value
            if (material3) shot(out, "$mode-neutral", 1280, 800, failures) { app(theme.copy(accent = dev.echodesktop.app.ui.player.Palette.Neutral), Screen.Home) }
            shot(out, "$mode-SidePanel", 340, 700, failures) {
                EchoTheme(theme, true) {
                    CoverBackdrop(player.state.value.current?.track?.cover)
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { QueuePanel(player, lyrics = {}, onClose = {}) }
                }
            }
            shot(out, "$mode-MiniPlayer", if (material3) 360 else 340, if (material3) 128 else 86, failures) {
                EchoTheme(theme, true) {
                    // Stretches the strip as the area that moves the real window does.
                    MiniStrip(player, theme.showsCover, null, false, {}, {}, {}, {}, draggable = { strip ->
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), propagateMinConstraints = true) { strip() }
                    })
                }
            }
        }
        store.setMode(ThemeMode.Glass)
    }

    /** Page of an album, page of an extension, and the dialogs. */
    private fun overThePages(
        out: File, tracks: List<Track>, actions: AppActions, store: ThemeStore, failures: MutableList<String>,
        app: @Composable (ThemeSettings, Screen) -> Unit,
    ) {
        val id = dev.echodesktop.app.builtin.OfflineExtension.ID
        val track = tracks.firstOrNull { it.album != null } ?: return
        val album = Screen.Media(id, checkNotNull(track.album))
        val dialogs = mapOf(
            "None" to null, "CreatePlaylist" to DialogRequest.CreatePlaylist(id), "TrackAudio" to DialogRequest.TrackAudio(id, track),
            "Confirm" to DialogRequest.Confirm("Delete playlist", "Delete \"Evening\"? This cannot be undone.") {},
        )
        for (mode in listOf(ThemeMode.Light, ThemeMode.Glass)) {
            store.setMode(mode)
            for ((name, dialog) in dialogs) {
                actions.dialog.value = dialog
                shot(out, "$mode-Album-$name", 1280, 800, failures) { app(store.settings.value, album) }
            }
            actions.dialog.value = null
            shot(out, "$mode-ExtensionDetails", 1280, 800, failures) {
                app(store.settings.value, Screen.ExtensionDetails(ExtensionType.MUSIC, id))
            }
        }
    }

    /** A source of radio stations, whose favourites are kept by Echo: home page, long list, search, library, wide menu. */
    private fun stations(
        out: File, container: AppContainer, navigator: Navigator, actions: AppActions, store: ThemeStore, failures: MutableList<String>, app: @Composable () -> Unit,
    ) {
        val before = container.extensions.current.value
        container.extensions.select(container.extensions.music.value.first { it.id == SampleRadio.ID })
        Thread.sleep(500)
        Snapshot.withMutableSnapshot { navigator.root(Screen.Library) }
        shot(out, "radio-library-empty", 1280, 800, failures, app)
        SampleRadio.stations.filterIndexed { i, _ -> i % 5 == 0 }.forEach { container.favourites.set(SampleRadio.ID, it, true) }
        container.pins.set(SampleRadio.ID, SampleRadio.stations[1], true)
        container.pins.set(dev.echodesktop.app.builtin.OfflineExtension.ID, dev.echodesktop.app.LikedTracks.playlist(), true)
        val list = Screen.FeedPage(SampleRadio.ID, "Jazz", SampleRadio.all())
        for (mode in listOf(ThemeMode.Glass, ThemeMode.Light)) {
            store.setMode(mode)
            for ((name, screen) in listOf("home" to Screen.Home, "library" to Screen.Library, "list" to list)) {
                Snapshot.withMutableSnapshot { navigator.root(screen) }
                shot(out, "$mode-radio-$name", 1280, 800, failures, app)
            }
        }
        store.setMode(ThemeMode.Glass)
        shot(out, "radio-list-narrow", 480, 800, failures, app)
        val found = dev.echodesktop.app.ui.screens.PageSearch().apply { query = "ha" }
        shot(out, "radio-search", 900, 800, failures) {
            EchoTheme(store.settings.value, true) {
                androidx.compose.material3.Surface {
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    val state = androidx.compose.runtime.remember { FeedState(scope) { SampleRadio.home() } }
                    androidx.compose.runtime.LaunchedEffect(state) { state.load() }
                    dev.echodesktop.app.ui.screens.FeedView(state, SampleRadio.ID, actions, null, searchIn = "Sample Radio", showFavourites = true, search = found)
                }
            }
        }
        if (material3) {
            container.settings.app.putBoolean("rail_expanded", true)
            Snapshot.withMutableSnapshot { navigator.root(Screen.Home) }
            shot(out, "radio-menu-open", 1280, 800, failures, app)
            container.settings.app.putBoolean("rail_expanded", false)
        }
        stationPlaying(out, container, navigator, actions, store, failures, app)
        before?.let(container.extensions::select)
        Thread.sleep(300)
    }

    /** While a station plays no lyrics are offered: player bar, side panel, full player left on its lyrics, mini player. */
    private fun stationPlaying(
        out: File, container: AppContainer, navigator: Navigator, actions: AppActions, store: ThemeStore, failures: MutableList<String>, app: @Composable () -> Unit,
    ) {
        val player = container.player ?: return
        val before = player.state.value
        SampleRadio.sound = File.createTempFile("station", ".wav").apply { deleteOnExit(); writeBytes(silentWav()) }.toURI().toString()
        player.play(SampleRadio.ID, SampleRadio.stations)
        Thread.sleep(1_500)
        player.pause()
        Thread.sleep(300)
        if (!player.state.value.isLive) failures += "the sample station does not play: ${player.state.value.error}"
        Snapshot.withMutableSnapshot { navigator.root(Screen.Home) }
        shot(out, "station-home", 1280, 800, failures, app)
        shot(out, "station-home-narrow", 480, 800, failures, app)
        Snapshot.withMutableSnapshot { fullPlayerTab = SidePanelTab.Lyrics; actions.nowPlayingOpen.value = true }
        shot(out, "station-NowPlaying", 1280, 800, failures, app)
        shot(out, "station-NowPlaying-narrow", 480, 800, failures, app)
        // Playing, with the sleep timer on: the wave, the turning shape, the minutes on the button.
        player.setSleepTimer(45 * 60_000L)
        player.togglePlay()
        Thread.sleep(700)
        for ((w, h) in listOf(1280 to 800, 1920 to 1080, 800 to 560)) shot(out, "station-playing-${w}x$h", w, h, failures, app)
        Snapshot.withMutableSnapshot { actions.nowPlayingOpen.value = false }
        shot(out, "station-playing-home", 1280, 800, failures, app)
        // Adverts, pointed out by hand.
        player.toggleAdBreak()
        Thread.sleep(300)
        if (player.state.value.adBreak == null) failures += "the adverts are not taken into account"
        for (w in listOf(1280, 480)) shot(out, "station-adverts-home-$w", w, 800, failures, app)
        Snapshot.withMutableSnapshot { actions.nowPlayingOpen.value = true }
        shot(out, "station-adverts-NowPlaying", 1280, 800, failures, app)
        player.toggleAdBreak()
        player.setSleepTimer(null)
        player.pause()
        Thread.sleep(300)
        Snapshot.withMutableSnapshot { actions.nowPlayingOpen.value = false }
        val theme = store.settings.value
        shot(out, "station-SidePanel", 340, 700, failures) {
            EchoTheme(theme, true) { androidx.compose.material3.Surface { QueuePanel(player, SidePanelTab.Lyrics, lyrics = { error("no lyrics for a station") }, onClose = {}) } }
        }
        if (material3) shot(out, "station-sleep", 720, 340, failures) {
            EchoTheme(theme, true) {
                androidx.compose.material3.Surface { androidx.compose.foundation.layout.Row { SleepChoices(null) {}; SleepChoices(44 * 60_000L) {} } }
            }
        }
        shot(out, "station-MiniPlayer", if (material3) 360 else 340, if (material3) 128 else 86, failures) {
            EchoTheme(theme, true) {
                MiniStrip(player, theme.showsCover, null, false, {}, {}, {}, {}, draggable = { strip ->
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), propagateMinConstraints = true) { strip() }
                })
            }
        }
        songOnAir(out, container, navigator, actions, store, failures, app)
        before.current?.let { player.play(it.extensionId, before.items.map { item -> item.track }, before.index) }
        Thread.sleep(1_500)
        player.pause()
        player.seekTo(2_200)
        Thread.sleep(300)
    }

    /** The station says what it plays: player, details, mini player, and the songs heard in the history. */
    private fun songOnAir(
        out: File, container: AppContainer, navigator: Navigator, actions: AppActions, store: ThemeStore, failures: MutableList<String>, app: @Composable () -> Unit,
    ) {
        val player = container.player ?: return
        SampleRadio.sound = File.createTempFile("station", ".wav").apply { deleteOnExit(); writeBytes(silentWav(title = "Paper Boats", artist = "The Lanterns")) }.toURI().toString()
        player.play(SampleRadio.ID, SampleRadio.stations)
        Thread.sleep(1_500)
        player.pause()
        Thread.sleep(300)
        val station = player.state.value.current
        if (player.state.value.byline != "The Lanterns · Harbour FM" || station == null) return failures.plusAssign("no song on air: ${player.state.value.byline}")
        val now = System.currentTimeMillis()
        for ((i, text) in listOf("Ada Quill - Slow Tide", "Copper Kites - North of Here", "Hollow Pines - Lamplight").withIndex()) {
            player.heard.add(checkNotNull(OnAirSong.parse(text, emptyList())), station, now + (i - 3) * 240_000L)
        }
        Snapshot.withMutableSnapshot { navigator.root(Screen.Home) }
        shot(out, "onair-home", 1280, 800, failures, app)
        shot(out, "onair-home-narrow", 480, 800, failures, app)
        Snapshot.withMutableSnapshot { navigator.root(Screen.History) }
        shot(out, "onair-history", 1280, 800, failures, app)
        Snapshot.withMutableSnapshot { fullPlayerTab = SidePanelTab.Info; actions.nowPlayingOpen.value = true }
        shot(out, "onair-NowPlaying", 1280, 800, failures, app)
        player.togglePlay()
        Thread.sleep(700)
        Snapshot.withMutableSnapshot { stationTab = StationTab.Stations }
        shot(out, "onair-NowPlaying-stations", 1280, 800, failures, app)
        Snapshot.withMutableSnapshot { stationTab = StationTab.Heard }
        shot(out, "onair-NowPlaying-narrow", 480, 800, failures, app)
        Snapshot.withMutableSnapshot { fullPlayerTab = SidePanelTab.Lyrics; actions.nowPlayingOpen.value = false }
        val theme = store.settings.value
        val withService: @Composable (@Composable () -> Unit) -> Unit = { content ->
            EchoTheme(theme, true) { CompositionLocalProvider(LocalSongSearch provides SongSearch("Sample Music") {}) { androidx.compose.material3.Surface { content() } } }
        }
        shot(out, "onair-SidePanel", 340, 900, failures) { withService { QueuePanel(player, SidePanelTab.Info, lyrics = {}, onClose = {}) } }
        shot(out, "onair-history-radio", 1000, 700, failures) { withService { HeardHistory(player, player.heard.items.value, actions) {} } }
        shot(out, "onair-MiniPlayer", if (material3) 360 else 340, if (material3) 128 else 86, failures) {
            EchoTheme(theme, true) {
                MiniStrip(player, theme.showsCover, null, false, {}, {}, {}, {}, draggable = { strip ->
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), propagateMinConstraints = true) { strip() }
                })
            }
        }
    }

    /** Lyrics while nobody sings, in the panel, larger, and in the mini player. */
    private fun instrumental(out: File, container: AppContainer, store: ThemeStore, failures: MutableList<String>) {
        val player = container.player ?: return
        val lines = listOf(Lyrics.Item("The lantern sways above the door", 0, 1_000), Lyrics.Item("♪", 1_000, 4_000), Lyrics.Item("And every boat comes home", 4_000, 6_000))
        val clock = LyricClock(player)
        for (mode in listOf(ThemeMode.Light, ThemeMode.Glass)) {
            store.setMode(mode)
            shot(out, "$mode-instrumental", 700, 300, failures) {
                EchoTheme(store.settings.value, true) {
                    val ink = MaterialTheme.colorScheme.onSurface
                    androidx.compose.material3.Surface {
                        androidx.compose.foundation.layout.Column {
                            for ((size, distance) in listOf(20f to 0, 34f to 0, 20f to 1)) {
                                LyricBreakLine(lines[1], distance, clock, size, 12.dp, ink.copy(alpha = 0.35f), ink, Modifier) {}
                            }
                            MiniLyricLines(lines, 1, true, LyricInk(ink, androidx.compose.ui.graphics.Color.Gray), androidx.compose.ui.text.TextStyle(), Modifier, clock = clock)
                        }
                    }
                }
            }
        }
        store.setMode(ThemeMode.Glass)
        sungWordShots(out, store, failures)
    }

    /** A line of two rows at several moments: each letter whole, in the colour of its own word. */
    private fun sungWordShots(out: File, store: ThemeStore, failures: MutableList<String>) {
        val text = "Bring my jolly puppy flying through the foggy spring day"
        val times = text.split(' ').let { all -> all.mapIndexed { i, word -> Lyrics.Item(if (i < all.lastIndex) "$word " else word, i * 400L, (i + 1) * 400L) } }
        val words = sungWords(text, times)
        shot(out, "sung-words", 1200, 560, failures) {
            EchoTheme(store.settings.value, true) {
                val light = lyricLight()
                val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                val style = MaterialTheme.typography.titleLarge.merge(fontSize = 40.sp, lineHeight = 52.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                androidx.compose.material3.Surface {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val parts = wordParts(measurer.measure(text, style, constraints = androidx.compose.ui.unit.Constraints(maxWidth = 560)), words, measurer)
                        for (i in 0 until 6) withTransform({ translate(20f + 600f * (i % 2), 20f + 180f * (i / 2)) }) { drawWords(parts, 1_350L + i * 260L, light) }
                    }
                }
            }
        }
    }

    private fun shot(out: File, name: String, w: Int, h: Int, failures: MutableList<String>, content: @Composable () -> Unit) {
        runCatching {
            val thread = RenderThread()
            val scene = onWindowThread { ImageComposeScene(w, h, Density(1f), coroutineContext = thread, content = content) }
            try {
                val start = System.nanoTime()
                var image: Image = onWindowThread { scene.render(0) }
                repeat(FRAMES) {
                    Thread.sleep(FRAME_GAP_MS)
                    image = onWindowThread {
                        thread.runPending()
                        scene.render(System.nanoTime() - start)
                    }
                }
                File(out, if (material3) "M3-$name.jpg" else "$name.jpg").writeBytes(encode(image))
                onWindowThread { scene.close() }
            } catch (e: InterfaceFrozen) {
                throw e // The window thread never comes back: the scene cannot be closed.
            } catch (e: Throwable) {
                onWindowThread { scene.close() }
                throw e
            }
        }.onFailure {
            if (it is InterfaceFrozen) throw InterfaceFrozen("$name: ${it.message}")
            failures += "$name: $it"
        }
    }

    /**
     * Compose always runs its delayed position updates (RectManager) on the window thread, whatever the
     * scene was given: drawn from another thread, both change the same list and corrupt it
     * ("LayoutNode not found in RectList"). So everything happens there, as in the real window.
     */
    private fun <T> onWindowThread(block: () -> T): T {
        val result = java.util.concurrent.CompletableFuture<Result<T>>()
        javax.swing.SwingUtilities.invokeLater { result.complete(runCatching(block)) }
        return try {
            result.get(FREEZE_S, java.util.concurrent.TimeUnit.SECONDS).getOrThrow()
        } catch (_: java.util.concurrent.TimeoutException) {
            // An endless layout or drawing: says where, and stops the test, since nothing more can be drawn.
            val stack = Thread.getAllStackTraces().entries.first { it.key.name.startsWith("AWT-EventQueue") }.value
            throw InterfaceFrozen("Interface frozen for $FREEZE_S s at:\n" + stack.take(120).joinToString("\n"))
        }
    }

    private class InterfaceFrozen(message: String) : AssertionError(message)

    /**
     * Keeps the work of the interface on the thread that draws, as the real window does. By default a
     * scene goes on with it on whichever background thread changed something, in the middle of a drawing.
     */
    private class RenderThread : kotlinx.coroutines.CoroutineDispatcher() {
        private val pending = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { pending += block }
        fun runPending() { while (true) (pending.poll() ?: return).run() }
    }

    /** A few silent WAV files (over 10 s: shorter ones are hidden) with long and non-Latin names, in artist/album folders with a cover. */
    private fun sampleLibrary(music: File): List<File> {
        val names = listOf(
            "Aurora Lindqvist/Northern Lights and the Very Long Album Title That Never Ends/01 Opening.wav",
            "Aurora Lindqvist/Northern Lights and the Very Long Album Title That Never Ends/02 A Track With An Exceptionally Long Name (Extended Remix).wav",
            "坂本 美雨/夜の歌/01 静かな夜.wav",
            "Les Étoiles/Café de la Gare/01 Été indien.wav",
            "Les Étoiles/Café de la Gare/02 Matin.wav",
            "Quartet/Live/01 Intro.wav",
            "Quartet/Déjà vu en été/01 Prélude.wav",
            "Quartet/Studio/01 Take.wav",
        )
        val files = names.map { File(music, it).apply { parentFile.mkdirs(); writeBytes(silentWav()) } }
        // Synced lyrics: the sung line, the next ones and a long one. On every track, because playback without
        // a sound card can run ahead and reach the next ones before the pause.
        val lyrics = listOf("A first line, already sung", "The lantern sways above the door", "And every boat comes home once more",
            "A much longer line that has to wrap onto two lines whatever the size of the window is", "Then a short one",
            "The tide goes out, the tide comes in", "Nothing is lost, let it begin", "One more line to fill the page", "And the last one")
            .mapIndexed { i, line -> "[00:%02d.00]%s".format(i, line) + if (material3) "\n" + wordTimes(line, i * 1_000L) else "" }.joinToString("\n")
        files.forEach { File(it.path.removeSuffix(".wav") + ".lrc").writeText(lyrics) }
        files.map { it.parentFile }.distinct().forEachIndexed { i, album ->
            val cover = java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_RGB)
            // Two colours per cover: the background of the full player shows both.
            val top = java.awt.Color.HSBtoRGB(i / 6f, 0.6f, 0.8f)
            val bottom = java.awt.Color.HSBtoRGB(i / 6f + 0.45f, 0.7f, 0.5f)
            for (y in 0 until 64) for (x in 0 until 64) cover.setRGB(x, y, if (x + y < 64) top else bottom)
            javax.imageio.ImageIO.write(cover, "png", File(album, "cover.png"))
        }
        return files
    }

    /** The words of a [line] sung one after the other during its second. */
    private fun wordTimes(line: String, start: Long): String {
        val words = line.split(' ').let { all -> all.mapIndexed { i, word -> if (i < all.lastIndex) "$word " else word } }
        val step = 1_000L / words.size
        return LrcFiles.formatWords(listOf(words.mapIndexed { i, word -> Lyrics.Item(word, start + i * step, start + (i + 1) * step) })).trim()
    }

    private fun silentWav(seconds: Int = 12, rate: Int = 8_000, title: String? = null, artist: String? = null): ByteArray {
        val data = rate * seconds * 2
        val tags = listOfNotNull(title?.let { "INAM" to it }, artist?.let { "IART" to it }).map { (name, text) -> name to text.toByteArray().let { it.copyOf((it.size + 2) / 2 * 2) } }
        val list = if (tags.isEmpty()) 0 else 4 + tags.sumOf { 8 + it.second.size }
        val extra = if (list == 0) 0 else 8 + list
        val b = java.nio.ByteBuffer.allocate(44 + extra + data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + extra + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        if (list > 0) {
            b.put("LIST".toByteArray()).putInt(list).put("INFO".toByteArray())
            tags.forEach { (name, text) -> b.put(name.toByteArray()).putInt(text.size).put(text) }
        }
        b.put("data".toByteArray()).putInt(data)
        return b.array()
    }

    /** JPEG, scaled down to at most [MAX_WIDTH] pixels wide (enough to judge a layout). */
    private fun encode(image: Image): ByteArray {
        val scale = minOf(1f, MAX_WIDTH.toFloat() / image.width)
        val shown = if (scale < 1f) {
            val surface = Surface.makeRasterN32Premul((image.width * scale).toInt(), (image.height * scale).toInt())
            surface.canvas.drawImageRect(image, Rect.makeWH(surface.width.toFloat(), surface.height.toFloat()))
            surface.makeImageSnapshot()
        } else image
        return requireNotNull(shown.encodeToData(EncodedImageFormat.JPEG, 72)).bytes
    }

    private companion object {
        const val FRAMES = 8
        const val FRAME_GAP_MS = 150L
        const val FREEZE_S = 60L
        const val MAX_WIDTH = 1400
    }
}
