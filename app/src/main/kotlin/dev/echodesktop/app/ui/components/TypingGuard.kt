package dev.echodesktop.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor

/**
 * Knows whether a text field of the window is taking keyboard input, so that window shortcuts
 * made of a plain character (Space) stay out of the way while the user types.
 *
 * Every Compose text field opens a text input session while it has the focus. Watching the
 * sessions covers all fields, dialogs included, without any code in the fields themselves.
 */
@OptIn(ExperimentalComposeUiApi::class)
class TypingGuard {
    /** A count, not a flag: moving between two fields may open one session before closing the other. */
    private var sessions = 0

    val isTyping: Boolean get() = sessions > 0

    private val interceptor = PlatformTextInputInterceptor { request, nextHandler ->
        sessions++
        try {
            nextHandler.startInputMethod(request)
        } finally {
            sessions--
        }
    }

    @Composable
    fun Watch(content: @Composable () -> Unit) = InterceptPlatformTextInput(interceptor, content)
}

@Composable
fun rememberTypingGuard(): TypingGuard = remember { TypingGuard() }

/** Play / pause: the media key always, Space only when it is not being typed in a text field. */
fun isPlayPauseShortcut(key: Key, ctrlPressed: Boolean, typing: Boolean): Boolean =
    key == Key.MediaPlayPause || (key == Key.Spacebar && !ctrlPressed && !typing)
