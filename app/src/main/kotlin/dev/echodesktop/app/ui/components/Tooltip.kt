package dev.echodesktop.app.ui.components

import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.TextSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/** Shows [text] above [content] when the mouse rests on it (an icon's label is only read by screen readers). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tooltip(text: String, content: @Composable () -> Unit) {
    TooltipArea(
        tooltip = {
            val colors = MaterialTheme.colorScheme
            Text(
                text, fontSize = TextSize.Small, color = colors.inverseOnSurface,
                modifier = Modifier.background(colors.inverseSurface, Corners.Pill).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        },
        delayMillis = TOOLTIP_DELAY_MS,
        tooltipPlacement = TooltipPlacement.ComponentRect(
            anchor = Alignment.TopCenter, alignment = Alignment.TopCenter, offset = DpOffset(0.dp, (-6).dp),
        ),
        content = content,
    )
}

internal const val TOOLTIP_DELAY_MS = 500
