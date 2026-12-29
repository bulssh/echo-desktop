package dev.echodesktop.app.ui.components

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuRepresentation
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Menu entry with an icon; an empty label draws a separator. */
class IconMenuItem(
    label: String, val icon: ImageVector?, val destructive: Boolean = false,
    val liveLabel: (suspend () -> String?)? = null, onClick: () -> Unit,
) : ContextMenuItem(label, onClick)

/** [label] at once, then the exact one ("Like" or "Unlike") when the extension has answered. */
@Composable
internal fun menuLabel(label: String, live: (suspend () -> String?)?): String {
    if (live == null) return label
    return produceState(label, label) { live()?.let { value = it } }.value
}

/** The menu of a long press comes up from the bottom of the screen, under the thumb. */
class EchoContextMenu : ContextMenuRepresentation {
    @Composable
    override fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>) {
        val close = { state.isOpen = false }
        val entries = remember { items() }
        BottomSheet(close) { entries.forEach { item -> SheetEntry(item) { close(); item.onClick() } } }
    }
}

/** What comes up from the bottom of the screen; it scrolls when it is higher. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BottomSheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 12.dp).navigationBarsPadding(), content = content)
    }

/** An entry of a sheet, or a space for the one without a name. */
@Composable
internal fun SheetEntry(item: ContextMenuItem, onClick: () -> Unit = item.onClick) = if (item.label.isEmpty()) Spacer(Modifier.height(8.dp)) else Entry(item, onClick)

@Composable
private fun Entry(item: ContextMenuItem, onClick: () -> Unit) {
    val entry = item as? IconMenuItem
    val colors = MaterialTheme.colorScheme
    val tint = if (entry?.destructive == true) colors.error else colors.onSurface
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Box(Modifier.size(24.dp)) { entry?.icon?.let { Icon(it, null, Modifier.size(24.dp), tint = tint) } }
        Text(menuLabel(item.label, entry?.liveLabel), style = MaterialTheme.typography.bodyLarge, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
