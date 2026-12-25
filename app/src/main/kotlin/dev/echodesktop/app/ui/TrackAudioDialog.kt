package dev.echodesktop.app.ui

import dev.echodesktop.app.ui.components.ConfirmButton
import androidx.compose.foundation.layout.fillMaxWidth
import dev.echodesktop.app.ui.components.RangeSlider
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.echodesktop.app.AudioPrefs
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.TrackAudio
import kotlin.math.roundToInt

/** Speed, pitch and bass of one track. Heard at once when it is the one being played. */
@Composable
internal fun TrackAudioDialog(prefs: AudioPrefs, request: DialogRequest.TrackAudio, close: () -> Unit) {
    val id = request.track.id
    var own by remember { mutableStateOf(prefs.forTrack(request.extensionId, id)) }
    val shown = own ?: TrackAudio(prefs.effects.value)
    fun change(audio: TrackAudio?) {
        own = audio
        prefs.setForTrack(request.extensionId, id, audio)
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(request.track.title) },
        text = {
            Column {
                Text(tr(if (own == null) "This track follows the general audio settings" else "This track has its own audio settings"))
                val setSpeed: (Float) -> Unit = { change(shown.copy(speed = (it * 20).roundToInt() / 20.0)) }
                Text(tr("Speed: {}", "%.2f×".format(shown.speed)))
                RangeSlider(shown.speed.toFloat(), setSpeed, 0.25f..3f, step = 0.05f, modifier = androidx.compose.ui.Modifier.fillMaxWidth(), bigStep = 0.25f)
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(shown.pitchWithSpeed, { change(shown.copy(pitchWithSpeed = it)) })
                    Text(tr("Change pitch with speed"))
                }
                val bass = 0f..AudioEffects.MAX_GAIN_DB.toFloat()
                val setBass: (Float) -> Unit = { change(shown.copy(bassBoostDb = it.roundToInt())) }
                Text(tr("Bass boost: {} dB", shown.bassBoostDb))
                RangeSlider(shown.bassBoostDb.toFloat(), setBass, bass, step = 1f, modifier = androidx.compose.ui.Modifier.fillMaxWidth())
            }
        },
        confirmButton = { ConfirmButton(onClick = close) { Text(tr("Close")) } },
        dismissButton = { TextButton(onClick = { change(null) }, enabled = own != null) { Text(tr("Use the general settings")) } },
    )
}
