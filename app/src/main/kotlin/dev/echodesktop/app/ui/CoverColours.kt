package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.components.shownCover
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.player.Palette

/** Colour found last: a window that opens starts with it, instead of the colours of the theme for a moment. */
private var lastAccent: Color? = null

/** The theme in the dominant colour of the current cover, when that setting is on. Each window follows the track by itself. */
@Composable
internal fun withCoverColours(theme: ThemeSettings, container: AppContainer): ThemeSettings {
    val version by container.settings.app.changes.collectAsState()
    val wanted = remember(version) { container.settings.app.getBoolean(KEY_APP_COLOR_FROM_COVER) ?: false }
    val playing = container.player?.state?.collectAsState()?.value
    val cover = (playing?.loadedTrack ?: playing?.current?.track)?.shownCover()
    var accent by remember { mutableStateOf(lastAccent) }
    LaunchedEffect(cover, wanted) {
        accent = if (wanted && cover != null) Palette.dominant(cover) else null
        lastAccent = accent
    }
    return accent?.let { theme.copy(accent = it) } ?: theme
}
