package dev.echodesktop.app.ui.player

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import dev.echodesktop.app.ui.hover
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.Tooltip
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.playback.PlayerUiState

/**
 * TrackMix toggle, right of Repeat: starts an endless mix from the current track (any
 * extension, local files included) or stops it. Greyed out when nothing is in the player.
 */
@Composable
fun TrackMixButton(state: PlayerUiState, player: PlayerController) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val enabled = state.current != null || state.trackMix || state.trackMixLoading
    val label = tr(if (state.trackMix || state.trackMixLoading) "Stop TrackMix" else "TrackMix: endless mix from this track")
    Tooltip(label) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).alpha(if (enabled) 1f else 0.35f)
                .background(if (hovered && enabled) colors.hover else Color.Transparent)
                .hoverable(interaction, enabled)
                .clickable(enabled = enabled, onClickLabel = label) { player.toggleTrackMix() },
            contentAlignment = Alignment.Center,
        ) {
            if (state.trackMixLoading) {
                dev.echodesktop.app.ui.components.Spinner(tag = "trackmix", size = 16.dp, strokeWidth = 2.dp, color = colors.primary)
            } else {
                Icon(LineIcons.TrackMix, label, Modifier.size(19.dp), tint = colors.onSurface.copy(alpha = if (state.trackMix || hovered) 1f else 0.6f))
            }
        }
    }
}
