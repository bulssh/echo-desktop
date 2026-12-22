package dev.echodesktop.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.Dialog
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Typing a space in a field (search bar, dialogs, settings…) must never pause the music. */
class TypingGuardTest {
    @Test
    fun spaceTogglesPlaybackOnlyOutsideTextFields() {
        assertTrue(isPlayPauseShortcut(Key.Spacebar, ctrlPressed = false, typing = false))
        assertFalse(isPlayPauseShortcut(Key.Spacebar, ctrlPressed = false, typing = true))
        assertFalse(isPlayPauseShortcut(Key.Spacebar, ctrlPressed = true, typing = false))
        assertFalse(isPlayPauseShortcut(Key.A, ctrlPressed = false, typing = false))
    }

    @Test
    fun mediaKeyWorksWhileTyping() {
        assertTrue(isPlayPauseShortcut(Key.MediaPlayPause, ctrlPressed = false, typing = true))
    }

    @Test
    fun searchBarKindOfFieldIsDetected() = checkField { BasicTextField(rememberTextFieldState(), it) }

    @Test
    fun settingsAndDialogKindOfFieldIsDetected() = checkField { OutlinedTextField(value = "", onValueChange = {}, modifier = it) }

    @Test
    fun loginKindsOfFieldAreDetected() {
        checkField { OutlinedTextField(state = rememberTextFieldState(), modifier = it) }
        checkField { OutlinedSecureTextField(state = rememberTextFieldState(), modifier = it) }
    }

    @Test
    fun fieldInsideADialogIsDetected() = checkField(inDialog = true) { OutlinedTextField(value = "", onValueChange = {}, modifier = it) }

    private fun checkField(inDialog: Boolean = false, field: @Composable (Modifier) -> Unit) {
        val guard = TypingGuard()
        val requester = FocusRequester()
        var focusManager: FocusManager? = null
        val body = @Composable {
            focusManager = LocalFocusManager.current
            Column { field(Modifier.focusRequester(requester)) }
        }
        val content = @Composable {
            guard.Watch { if (inDialog) Dialog(onDismissRequest = {}) { body() } else body() }
        }
        val scene = ImageComposeScene(400, 300, Density(1f), content = content)
        try {
            scene.settle()
            assertFalse(guard.isTyping, "no field has the focus yet")
            requester.requestFocus()
            scene.settle()
            assertTrue(guard.isTyping, "the focused field takes the keyboard")
            focusManager!!.clearFocus(force = true)
            scene.settle()
            assertFalse(guard.isTyping, "Space is a shortcut again once the field loses the focus")
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.settle() = repeat(FRAMES) { render(it * FRAME_NANOS) }

    private companion object {
        const val FRAMES = 5
        const val FRAME_NANOS = 16_000_000L
    }
}
