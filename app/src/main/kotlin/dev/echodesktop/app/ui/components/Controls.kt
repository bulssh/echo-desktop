package dev.echodesktop.app.ui.components

import dev.echodesktop.app.ui.TextSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.LocalAccent
import dev.echodesktop.app.ui.hover
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.app.ui.pane
import dev.echodesktop.app.ui.player.ThinSlider
import dev.echodesktop.app.ui.rail
import dev.echodesktop.app.ui.selected

// Controls shared by every screen, so that they all look the same. The main button of a page is the
// Material `Button` (filled with the text colour), the discreet one is `TextButton`.

/** Every other button: a light wash, no border. */
@Composable
fun SecondaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick, modifier, enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (Look.material3) colors.secondaryContainer else colors.hover,
            contentColor = if (Look.material3) colors.onSecondaryContainer else colors.onSurface,
            disabledContainerColor = colors.pane, disabledContentColor = colors.onSurface.copy(alpha = 0.4f),
        ),
        contentPadding = PaddingValues(horizontal = 18.dp),
        content = content,
    )
}

/** One choice among several, or a tab: only the current one has a shape. */
@Composable
fun ChoiceChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    if (Look.material3) return ConnectedChoice(selected, hovered, enabled, onClick, interaction, modifier, label)
    Box(
        modifier.heightIn(min = 36.dp).clip(Corners.Pill)
            .background(if (selected) colors.selected else if (hovered && enabled) colors.hover else Color.Transparent)
            .hoverable(interaction)
            .selectable(selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides MaterialTheme.typography.labelLarge,
            LocalContentColor provides if (!enabled) colors.onSurface.copy(alpha = 0.4f) else if (selected) colors.onSurface else colors.onSurfaceVariant,
            content = label,
        )
    }
}

/** Material 3 choice: neighbours nearly touch; the current one takes the main colour and becomes round. */
@Composable
private fun ConnectedChoice(
    selected: Boolean, hovered: Boolean, enabled: Boolean, onClick: () -> Unit, interaction: MutableInteractionSource, modifier: Modifier, label: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 6.dp else if (selected) 20.dp else 10.dp, Springs.fast())
    val back by animateColorAsState(
        if (selected) colors.primary else if (hovered && enabled) colors.secondaryContainer else colors.surfaceContainerHighest, Springs.effects(),
    )
    Box(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(corner.coerceAtLeast(0.dp))).background(back).hoverable(interaction)
            .selectable(selected, interaction, null, enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides MaterialTheme.typography.labelLarge,
            LocalContentColor provides when {
                !enabled -> colors.onSurface.copy(alpha = 0.38f)
                selected -> colors.onPrimary
                else -> colors.onSurface
            },
            content = label,
        )
    }
}

/** Space between the choices of one group. */
val ChoiceGap: Dp get() = if (Look.material3) 3.dp else 8.dp

/** On / off: the one control that shows the accent colour. */
@Composable
fun EchoSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val accent = LocalAccent.current
    if (Look.material3) {
        return Switch(checked, onCheckedChange, modifier, enabled = enabled, thumbContent = if (checked) {
            { Icon(LineIcons.Check, null, Modifier.size(SwitchDefaults.IconSize)) }
        } else null)
    }
    Switch(
        checked, onCheckedChange, modifier, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = accent, checkedBorderColor = Color.Transparent,
            checkedThumbColor = if (accent.luminance() > 0.4f) Color(0xFF15181C) else Color.White,
            uncheckedTrackColor = colors.rail, uncheckedBorderColor = Color.Transparent, uncheckedThumbColor = Color.White,
            disabledUncheckedTrackColor = colors.hover, disabledUncheckedBorderColor = Color.Transparent,
            disabledCheckedBorderColor = Color.Transparent,
        ),
    )
}

/** [ThinSlider] over any [range]; the arrow keys move by [step], Shift + arrows and Page keys by [bigStep]. */
@Composable
fun RangeSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    modifier: Modifier = Modifier,
    bigStep: Float = step * 5,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    ThinSlider(
        (value - range.start) / span, { onValueChange((range.start + it * span).coerceIn(range)) }, modifier, onValueChangeFinished,
        keyStep = step / span, keyBigStep = bigStep / span,
    )
}

@Composable
private fun fieldColors() = MaterialTheme.colorScheme.let { c ->
    TextFieldDefaults.colors(
        focusedContainerColor = c.selected, unfocusedContainerColor = c.hover, disabledContainerColor = c.pane, errorContainerColor = c.hover,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
        focusedLabelColor = c.onSurfaceVariant,
    )
}

/** Text field: a pill for one line, a pane for several. */
@Composable
fun EchoField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
) = TextField(
    value, onValueChange, modifier, enabled = enabled, textStyle = textStyle, label = label, placeholder = placeholder,
    isError = isError, singleLine = singleLine, shape = if (singleLine) Corners.Pill else Corners.Pane, colors = fieldColors(),
)

/** One-line field bound to a [state]; [secret] hides what is typed. */
@Composable
fun EchoField(state: TextFieldState, label: @Composable () -> Unit, maxLength: Int, modifier: Modifier = Modifier, secret: Boolean = false) {
    val limit = InputTransformation.maxLengthTrim(maxLength)
    if (secret) {
        SecureTextField(state, modifier, label = { label() }, inputTransformation = limit, shape = Corners.Pill, colors = fieldColors())
    } else {
        TextField(
            state, modifier, label = { label() }, inputTransformation = limit, lineLimits = TextFieldLineLimits.SingleLine,
            shape = Corners.Pill, colors = fieldColors(),
        )
    }
}

/** Entry of a `DropdownMenu`, in the weight of the running text. */
@Composable
fun MenuText(text: String, fontWeight: FontWeight = FontWeight.Normal) = Text(text, fontSize = TextSize.Body, fontWeight = fontWeight)

/** Main answer of a dialog: a filled button in the Material 3 look. */
@Composable
fun ConfirmButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    if (Look.material3) Button(onClick, enabled = enabled, content = content) else TextButton(onClick, enabled = enabled, content = content)

/** Box around related content. */
@Composable
fun Pane(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(Corners.Pane).background(MaterialTheme.colorScheme.pane), content = content)

/** Icon without a frame: a light round under the pointer. */
@Composable
fun RoundButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        modifier.size(size).clip(Corners.Pill).background(if (hovered && enabled) colors.hover else Color.Transparent)
            .hoverable(interaction).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(iconSize), tint = colors.onSurface.copy(alpha = if (enabled) 1f else 0.35f)) }
}
