package dev.echodesktop.app.ui.m3

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.AppInfo
import dev.echodesktop.app.ui.components.LocalUiActive
import dev.echodesktop.app.ui.m3.FlowerArt.flower
import kotlinx.coroutines.launch

/** Whether the logo still has its launch to play: when Echo starts, and when its window comes back from the notification area. */
internal object FlowerLaunch {
    @Volatile var pending = true
}

/**
 * The logo inside the window, in the colours of the player: they follow the theme and the cover. It
 * bursts and opens when Echo starts and on a click, shakes under the pointer, and its triangle is a
 * note while music plays. Nothing is redrawn between two moves.
 */
@Composable
fun FlowerLogo(playing: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val colours = FlowerColours(colors.primary, colors.onPrimary)
    val sign by animateFloatAsState(if (playing) 1f else 0f, Springs.default())
    var pose by remember { mutableStateOf(if (FlowerLaunch.pending) FlowerPose.Hidden else FlowerPose.Rest) }
    var shake by remember { mutableStateOf(FlowerShake.None) }
    val active = LocalUiActive.current
    val scope = rememberCoroutineScope()
    suspend fun play(seconds: Float, at: (Float) -> FlowerPose) = try {
        overFrames(seconds) { pose = at(it) }
    } finally {
        pose = FlowerPose.Rest
    }
    LaunchedEffect(active) {
        when {
            // Already played, maybe by the logo of the other menu.
            !FlowerLaunch.pending -> pose = FlowerPose.Rest
            active -> {
                FlowerLaunch.pending = false
                play(FlowerMotion.LAUNCH_S, FlowerMotion::launch)
            }
            else -> pose = FlowerPose.Hidden
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(hovered) {
        if (!hovered) return@LaunchedEffect
        try {
            overFrames(FlowerMotion.SHAKE_S) { shake = FlowerMotion.shake(it) }
        } finally {
            shake = FlowerShake.None
        }
    }
    Box(
        modifier.size(size).clip(RoundedCornerShape(size / 3)).hoverable(interaction)
            .clickable(interaction, null, role = Role.Button) {
                if (pose === FlowerPose.Rest) scope.launch { play(FlowerMotion.CLICK_S, FlowerMotion::click) }
            }
            .semantics { contentDescription = AppInfo.NAME },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * ART)) { flower(colours, pose, shake, sign) }
    }
}

/** Part of the logo's box taken by the flower: the rest leaves room for its moves. */
private const val ART = 0.78f

/** Longest step between two drawings: a slow frame, as when Echo starts, delays the move instead of cutting it. */
private const val LONGEST_STEP_S = 0.05f

/** Calls [draw] at every frame with the seconds gone by, until [seconds]. */
private suspend fun overFrames(seconds: Float, draw: (Float) -> Unit) {
    var last = withFrameNanos { it }
    var t = 0f
    while (t < seconds) {
        draw(t)
        val now = withFrameNanos { it }
        t += ((now - last) / 1e9f).coerceIn(0f, LONGEST_STEP_S)
        last = now
    }
}
