package dev.echodesktop.app.platform

import android.os.Process
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.ConfirmButton
import dev.echodesktop.app.ui.screens.Toggle
import dev.echodesktop.app.voice.SongListening
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

/** Whether songs may be listened to now, to place their words; nothing while the setting is off. */
fun listeningAllowed(): Flow<Boolean> = SongListening.allowed

fun listeningPaused(): Boolean = SongListening.isPaused

fun prepareListening() {
    Process.setThreadPriority(SongDecoder.PRIORITY)
    SongListening.load()
}

/** Off by default: the phone works hard for it. Nothing starts before the warning is accepted. */
@Composable
internal fun ListeningSetting(container: AppContainer) {
    if (!SongListening.isSupported) return
    val state by SongListening.state.collectAsState()
    var warning by rememberSaveable { mutableStateOf(false) }
    val now = state
    val summary = when (now) {
        is SongListening.State.Downloading -> tr("Downloading: {}%", (now.part * 100).roundToInt())
        SongListening.State.Failed -> tr("The download failed. Check the connection and try again.")
        else -> tr("When no service has the times of the words, Echo finds them by listening to the song on the phone")
    }
    Toggle(tr("Word-by-word lyrics by listening (experimental)"), summary, now == SongListening.State.On || now is SongListening.State.Downloading) { on ->
        if (on) warning = true else SongListening.turnOff(container.settings.app, container.scope)
    }
    if (warning) AlertDialog(
        onDismissRequest = { warning = false },
        title = { Text(tr("This uses a lot of resources")) },
        text = {
            Text(
                listOf(
                    tr("Listening to songs makes the processor work hard: the phone may get warm and its battery runs down faster."),
                    tr("This is experimental: some words may light up at the wrong time."),
                    tr("About 40 MB will be downloaded, which take 70 MB on the phone. Turning this off removes them."),
                ).joinToString("\n\n"),
            )
        },
        confirmButton = { ConfirmButton(onClick = { warning = false; SongListening.turnOn(container.settings.app, container.http, container.scope) }) { Text(tr("Turn on")) } },
        dismissButton = { TextButton(onClick = { warning = false }) { Text(tr("Cancel")) } },
    )
}
