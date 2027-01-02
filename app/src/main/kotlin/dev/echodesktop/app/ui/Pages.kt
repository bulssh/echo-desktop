package dev.echodesktop.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.Availability
import dev.echodesktop.app.ui.components.friendlyTitle
import dev.echodesktop.app.ui.components.loginTarget
import dev.echodesktop.app.ui.screens.DownloadsScreen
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
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.core.telemetry.Telemetry

// What the window of the desktop and the screen of the phone have in common.

const val KEY_DYNAMIC_PLAYER = "dynamic_player"
const val KEY_APP_COLOR_FROM_COVER = "player_app_color"
const val KEY_ANIMATIONS = "animations"
const val KEY_SHOW_VIDEO = "show_video"

/** Audio file on this computer for a track (local file or finished download), whose saved .lrc lyrics work offline. */
fun localLyricsAudio(container: AppContainer): (extensionId: String, trackId: String) -> java.io.File? =
    { extensionId: String, trackId: String ->
        if (extensionId == dev.echodesktop.app.builtin.OfflineExtension.ID) java.io.File(trackId)
        // Same lookup as playback, so the lyrics always belong to the file being played.
        else container.player?.let { player ->
            // The whole track when it is the one playing: in Unified, only the track tells its service.
            val track = player.state.value.current?.track?.takeIf { it.id == trackId } ?: dev.brahmkshatriya.echo.common.models.Track(trackId, "")
            // A file of this computer is the same one in Unified.
            if (track.extras[dev.echodesktop.app.builtin.OfflineExtension.KEY_LOCAL] == "true") java.io.File(trackId) else player.downloadedFile(extensionId, track)
        }
    }

/** Lyrics are saved only next to files the app downloaded, never in the user's own music folders. */
fun keepLyricsFor(container: AppContainer): (java.io.File) -> Boolean = { file ->
    runCatching { file.canonicalPath.startsWith(container.paths.downloads.canonicalPath + java.io.File.separator) }.getOrDefault(false)
}

/** Sends the messages and the errors of the application to the notifications. */
@Composable
internal fun ShowReports(container: AppContainer, navigator: Navigator, /** What covers the pages, closed before one is opened. */ uncover: () -> Unit = {}) {
    // On a phone, a touch on the report itself leads to its page.
    fun open(screen: Screen?): (() -> Unit)? = if (IS_DESKTOP || screen == null) null else ({ uncover(); navigator.open(screen) })
    LaunchedEffect(Unit) { NotificationCenter.uncover = uncover }
    LaunchedEffect(Unit) {
        container.events.messages.collect { 
            NotificationCenter.post(false, dev.echodesktop.app.i18n.I18n.message(it.message), "", open = open(container.events.subjectOf(it)?.let(ReportTarget::of)))
        }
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
                action = login?.let { l -> tr("Log in") to { uncover(); navigator.open(Screen.Login(l.type, l.id)); Unit } },
                open = open(ReportTarget.of(e, container.events.subjectOf(e))),
            )
        }
    }
}

/** What can be played without a connection. */
@Composable
internal fun rememberAvailability(container: AppContainer): Availability {
    val downloadTasks by container.downloads.tasks.collectAsState()
    return remember(downloadTasks) {
        val done = downloadTasks.filter { it.status == dev.echodesktop.core.downloads.DownloadTask.Status.Completed }
        Availability(
            done.map { it.context.track.id }.toSet(),
            done.mapNotNull { it.context.context?.id }.toSet(),
        )
    }
}

/** The page shown in the main area. */
@Composable
internal fun Page(
    screen: Screen,
    container: AppContainer,
    navigator: Navigator,
    actions: AppActions,
    themeStore: ThemeStore,
    searchHistory: SearchHistory,
    current: MusicExtension?,
    currentTrackId: String?,
    diagnostics: @Composable () -> Unit = {},
) = androidx.compose.runtime.CompositionLocalProvider(LocalPageMemory provides androidx.compose.runtime.remember(screen) { navigator.memoryOf(screen) }) {
    PageOf(screen, container, navigator, actions, themeStore, searchHistory, current, currentTrackId, diagnostics)
}

@Composable
private fun PageOf(
    screen: Screen,
    container: AppContainer,
    navigator: Navigator,
    actions: AppActions,
    themeStore: ThemeStore,
    searchHistory: SearchHistory,
    current: MusicExtension?,
    currentTrackId: String?,
    diagnostics: @Composable () -> Unit,
) {
    when (screen) {
        Screen.Extensions -> ExtensionsScreen(container, navigator, actions)
        Screen.Settings -> SettingsScreen(container, themeStore, onRestart = actions.restart) { navigator.root(Screen.Diagnostics) }
        Screen.Diagnostics -> diagnostics()
        Screen.Downloads -> DownloadsScreen(container) { navigator.root(Screen.Offline) }
        Screen.Offline -> dev.echodesktop.app.ui.screens.OfflineScreen(container, actions) { navigator.root(Screen.Downloads) }
        Screen.History -> BelowBar { dev.echodesktop.app.ui.screens.HistoryScreen(container, actions, currentTrackId) }
        is Screen.ExtensionDetails -> ExtensionDetailsScreen(container, navigator, actions, screen.type, screen.id)
        is Screen.Login -> LoginScreen(container, navigator, screen.type, screen.id)
        else -> {
            if (current == null) return BelowBar { NoExtension { navigator.root(Screen.Extensions) } }
            when (screen) {
                Screen.Home -> HomeScreen(current, actions, currentTrackId, container.player)
                Screen.Library -> LibraryScreen(current, actions, currentTrackId)
                Screen.Search -> if (SearchModel.submitted(current.id) == null) BelowBar { SearchScreen(current, actions, currentTrackId, searchHistory, searchHistory::add) }
                    else SearchScreen(current, actions, currentTrackId, searchHistory, searchHistory::add)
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
