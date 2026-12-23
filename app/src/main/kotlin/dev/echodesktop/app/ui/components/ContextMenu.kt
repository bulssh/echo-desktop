package dev.echodesktop.app.ui.components

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuRepresentation
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.rememberPopupPositionProviderAtPosition

/** Context menu entry with an icon; a `null` label draws a separator. */
class IconMenuItem(
    label: String, val icon: ImageVector?, val destructive: Boolean = false,
    val liveLabel: (suspend () -> String?)? = null, onClick: () -> Unit,
) : ContextMenuItem(label, onClick)

/** [label] at once, then the exact one ("Like" or "Unlike") when the extension has answered. */
@Composable
internal fun menuLabel(label: String, live: (suspend () -> String?)?): String {
    if (live == null) return label
    return androidx.compose.runtime.produceState(label, label) { live()?.let { value = it } }.value
}

/**
 * Right-click menu drawn in the app's own colours (the default one is a white Swing-like box):
 * dark surface, thin border, soft shadow, an icon per entry and a hover highlight.
 */
class EchoContextMenu : ContextMenuRepresentation {
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    override fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>) {
        val status = state.status as? ContextMenuState.Status.Open ?: return
        val close = { state.status = ContextMenuState.Status.Closed }
        Popup(
            popupPositionProvider = rememberPopupPositionProviderAtPosition(positionPx = status.rect.center, offset = DpOffset(2.dp, 2.dp)),
            onDismissRequest = close,
            properties = PopupProperties(focusable = true),
        ) {
            val colors = MaterialTheme.colorScheme
            val shape = RoundedCornerShape(8.dp)
            Column(
                Modifier.width(IntrinsicSize.Max).widthIn(min = 210.dp, max = 320.dp).shadow(14.dp, shape).clip(shape)
                    .background(colors.surfaceContainerHigh).border(1.dp, colors.outlineVariant, shape).padding(5.dp),
            ) {
                items().forEach { item ->
                    if (item.label.isEmpty()) {
                        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.outlineVariant)
                    } else {
                        MenuRow(item) { close(); item.onClick() }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(item: ContextMenuItem, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val icon = (item as? IconMenuItem)?.icon
    val tint = if ((item as? IconMenuItem)?.destructive == true) colors.error else colors.onSurface
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp))
            .background(if (hovered) colors.surfaceContainerHighest else Color.Transparent)
            .hoverable(interaction).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(Modifier.size(17.dp), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, null, Modifier.size(17.dp), tint = if (hovered) tint else tint.copy(alpha = 0.75f))
        }
        Text(menuLabel(item.label, (item as? IconMenuItem)?.liveLabel), fontSize = 13.sp, fontWeight = FontWeight(500), color = tint, maxLines = 1)
    }
}
