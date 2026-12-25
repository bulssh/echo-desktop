package dev.echodesktop.app.ui.m3

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.LeftToRight
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.Spinner
import dev.echodesktop.app.ui.components.Tooltip

/** Springs of the look: movements bounce a little, colours and opacity never do. */
object Springs {
    fun <T> fast(): AnimationSpec<T> = spring(0.6f, 800f)
    fun <T> default(): AnimationSpec<T> = spring(0.8f, 380f)
    fun <T> slow(): AnimationSpec<T> = spring(0.8f, 200f)
    fun <T> effects(): AnimationSpec<T> = spring(1f, 1600f)

    /** The same ones in the type that page and text transitions ask for. */
    fun effectsF(): FiniteAnimationSpec<Float> = spring(1f, 1600f)
    fun offset(): FiniteAnimationSpec<IntOffset> = spring(0.8f, 380f)
}

/**
 * Button whose shape tells its state: round at rest (or a rounded square when [square]), its corners
 * tighten under the click.
 */
@Composable
fun MorphButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    square: Boolean = false,
    enabled: Boolean = true,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    tooltip: Boolean = true,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
    inner: @Composable RowScope.() -> Unit,
) {
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val corner by animateDpAsState(if (pressed) height / 5 else if (square) height * 0.3f else height / 2, Springs.fast())
    val base = if (hovered && enabled) content.copy(alpha = 0.08f).compositeOver(container) else container
    val button = @Composable { outer: Modifier ->
        Row(
            outer.height(height).clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
                .background(if (enabled) base else base.copy(alpha = base.alpha * 0.5f))
                .hoverable(interaction)
                .clickable(interaction, null, enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            CompositionLocalProvider(LocalContentColor provides if (enabled) content else content.copy(alpha = 0.38f)) { inner() }
        }
    }
    if (tooltip) Tooltip(label) { button(modifier) } else button(modifier)
}

/** [MorphButton] with an icon alone. */
@Composable
fun MorphIconButton(
    icon: ImageVector,
    label: String,
    size: Dp = 56.dp,
    iconSize: Dp = 24.dp,
    square: Boolean = false,
    enabled: Boolean = true,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    onClick: () -> Unit,
) = MorphButton(onClick, label, Modifier.width(size), size, square, enabled, container, content) { Icon(icon, label, Modifier.size(iconSize)) }

/**
 * Previous, play / pause and next: the button under the click widens and its neighbours make room.
 * Play is round on pause and square while music plays.
 */
@Composable
fun TransportGroup(
    paused: Boolean, loading: Boolean, canNext: Boolean,
    onPrevious: () -> Unit, onPlay: () -> Unit, onNext: () -> Unit,
    height: Dp = 56.dp, playWidth: Dp = 96.dp, gap: Dp = 8.dp, tag: String = "player bar", tooltip: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val sources = remember { List(3) { MutableInteractionSource() } }
    val pressed = sources.map { it.collectIsPressedAsState().value }
    @Composable
    fun width(i: Int, base: Dp): Dp {
        val grow = height * 0.2f
        val target = when {
            pressed[i] -> base + grow
            i == 1 && (pressed[0] || pressed[2]) -> base - grow
            i != 1 && pressed[1] -> base - grow / 2
            else -> base
        }
        return animateDpAsState(target, Springs.fast()).value.coerceAtLeast(0.dp)
    }
    LeftToRight {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
            MorphButton(onPrevious, tr("Previous"), Modifier.width(width(0, height)), height, interaction = sources[0], tooltip = tooltip) {
                Icon(LineIcons.Rewind, tr("Previous"), Modifier.size(height * 0.43f))
            }
            MorphButton(
                onPlay, tr(if (paused) "Play" else "Pause"), Modifier.width(width(1, playWidth)), height, square = !paused,
                container = colors.primary, content = colors.onPrimary, interaction = sources[1], tooltip = tooltip,
            ) {
                if (loading) Spinner(tag = tag, size = height * 0.4f, strokeWidth = 3.dp, color = colors.onPrimary)
                else PlayPauseIcon(paused, Modifier.size(height * 0.5f))
            }
            MorphButton(onNext, tr("Next"), Modifier.width(width(2, height)), height, enabled = canNext, interaction = sources[2], tooltip = tooltip) {
                Icon(LineIcons.Forward, tr("Next"), Modifier.size(height * 0.43f))
            }
        }
    }
}

/** One sign shrinks into the other. */
@Composable
fun PlayPauseIcon(paused: Boolean, modifier: Modifier = Modifier) {
    val t by animateFloatAsState(if (paused) 0f else 1f, Springs.fast())
    Box(modifier, contentAlignment = Alignment.Center) {
        @Composable
        fun sign(icon: ImageVector, shown: Float, label: String?) = Icon(icon, label, Modifier.matchParentSize().graphicsLayer {
            val s = 0.6f + 0.4f * shown
            scaleX = s; scaleY = s
            alpha = shown.coerceIn(0f, 1f)
            rotationZ = (1 - shown) * 45f
        })
        if (t < 0.99f) sign(LineIcons.Play, 1 - t, if (paused) tr("Play") else null)
        if (t > 0.01f) sign(LineIcons.Pause, t, if (paused) null else tr("Pause"))
    }
}

/** Space around the icon of a labelled button. */
internal fun Modifier.buttonPadding() = padding(horizontal = 24.dp)
