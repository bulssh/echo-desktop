package androidx.compose.foundation

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

// Parts of the desktop version of Compose that serve a mouse. A finger needs none of them: they draw nothing.

object ScrollbarAdapter

@Suppress("UNUSED_PARAMETER")
fun rememberScrollbarAdapter(state: LazyListState) = ScrollbarAdapter

@Suppress("UNUSED_PARAMETER")
fun rememberScrollbarAdapter(state: LazyGridState) = ScrollbarAdapter

@Suppress("UNUSED_PARAMETER")
fun rememberScrollbarAdapter(state: ScrollState) = ScrollbarAdapter

@Suppress("UNUSED_PARAMETER")
@Composable
fun VerticalScrollbar(adapter: ScrollbarAdapter, modifier: Modifier = Modifier) = Unit

@Suppress("UNUSED_PARAMETER")
@Composable
fun HorizontalScrollbar(adapter: ScrollbarAdapter, modifier: Modifier = Modifier) = Unit

interface TooltipPlacement {
    class ComponentRect(val anchor: Alignment = Alignment.BottomCenter, val alignment: Alignment = Alignment.BottomCenter, val offset: DpOffset = DpOffset(0.dp, 0.dp)) : TooltipPlacement
}

/** The text of an icon is read by the screen reader; nothing rests on it to show it. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun TooltipArea(
    tooltip: @Composable () -> Unit, modifier: Modifier = Modifier, delayMillis: Int = 500,
    tooltipPlacement: TooltipPlacement = TooltipPlacement.ComponentRect(), content: @Composable () -> Unit,
) = Box(modifier) { content() }
