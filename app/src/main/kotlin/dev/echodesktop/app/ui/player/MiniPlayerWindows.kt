package dev.echodesktop.app.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.SwingWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.WindowDecoration
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import dev.echodesktop.app.ui.WindowsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Dimension

/**
 * One mini player window. Opening or closing the lyrics strip needs a new native window (its
 * transparency is fixed once shown), so each one gets its own [state], already at its final size.
 * With a shared state resized afterwards, the new window opened at the old size, and its first
 * "resized" event could restore that size for good: an empty white area instead of the lyrics.
 */
class MiniPlayerWindow(val lyrics: Boolean, val state: WindowState) {
    /** The window that replaces this one: same place, its bottom edge does not move. */
    fun toggled(): MiniPlayerWindow {
        val size = miniPlayerSize(!lyrics)
        val from = state.position
        val position = if (from is WindowPosition.Absolute) {
            WindowPosition(from.x, from.y + miniPlayerSize(lyrics).height - size.height)
        } else {
            from
        }
        return MiniPlayerWindow(!lyrics, WindowState(position = position, size = size))
    }
}

/**
 * The mini player on screen. When the lyrics strip opens or closes, the old window stays until the
 * new one, opened underneath, has drawn its content: the player never leaves the screen.
 */
class MiniPlayerWindows(first: MiniPlayerWindow) {
    /** The window in use, and during a replacement the one it is about to replace. */
    var current by mutableStateOf(first)
        private set
    var leaving by mutableStateOf<MiniPlayerWindow?>(null)
        private set

    /** Whether [current] has drawn its content and may come to the front. */
    var drawn by mutableStateOf(true)
        private set

    /** Starts the replacement. False when one is already under way: the click is ignored. */
    fun toggle(): Boolean {
        if (leaving != null) return false
        val next = current.toggled()
        leaving = current
        drawn = false
        current = next
        return true
    }

    /** Opens or closes the strip once a replacement under way is over; nothing when it already is as asked. */
    suspend fun show(lyrics: Boolean) {
        snapshotFlow { leaving }.first { it == null }
        if (current.lyrics != lyrics) toggle()
    }

    fun markDrawn(window: MiniPlayerWindow) {
        if (window === current) drawn = true
    }

    fun finish(window: MiniPlayerWindow) {
        if (window === current) leaving = null
    }
}

private const val DRAW_FRAMES = 3
private const val DRAW_TIMEOUT_MS = 1_500L
private const val PRESENT_MS = 60L

/** Windows fades a new window in for about 200 ms: the old one stays behind it meanwhile. */
private const val FADE_IN_MS = 220L

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MiniPlayerWindowHost(
    windows: MiniPlayerWindows,
    title: String,
    icon: Painter?,
    pane: Color,
    onClose: () -> Unit,
    content: @Composable FrameWindowScope.(MiniPlayerWindow) -> Unit,
) {
    for (mini in listOfNotNull(windows.leaving, windows.current)) {
        key(mini) {
            SwingWindow(
                onCloseRequest = onClose,
                state = mini.state,
                title = title,
                decoration = WindowDecoration.Undecorated(),
                // Lyrics float over the desktop: transparent window (the player strip draws its own pane).
                transparent = mini.lyrics,
                // Until it is drawn, the new window stays under the old one.
                alwaysOnTop = mini !== windows.current || windows.drawn,
                resizable = false,
                icon = icon,
                init = { window ->
                    // Until its first frame an opaque window shows its own background, white by default.
                    if (!mini.lyrics) {
                        val color = java.awt.Color(pane.copy(alpha = 1f).toArgb())
                        window.background = color
                        window.contentPane.background = color
                    }
                },
            ) {
                DisposableEffect(window) {
                    val size = miniPlayerSize(mini.lyrics)
                    val stop = WindowsScreen.keepSize(window, Dimension(size.width.value.toInt(), size.height.value.toInt()))
                    onDispose { stop() }
                }
                LaunchedEffect(window) {
                    // Never wait for good: a player drawn a little late is better than two windows.
                    withTimeoutOrNull(DRAW_TIMEOUT_MS) {
                        while (!window.isShowing) delay(10)
                        repeat(DRAW_FRAMES) { withFrameNanos { } }
                        delay(PRESENT_MS)
                    }
                    windows.markDrawn(mini)
                    delay(FADE_IN_MS)
                    windows.finish(mini)
                }
                content(mini)
            }
        }
    }
}
