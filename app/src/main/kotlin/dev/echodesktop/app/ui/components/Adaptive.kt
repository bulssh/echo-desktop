package dev.echodesktop.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Widest a page of text and settings gets: on ultra-wide windows, lines stay readable. */
val READABLE_WIDTH = 1100.dp

/** Keeps a page left-aligned and at most [max] wide, whatever the size of the window. */
fun Modifier.readableWidth(max: Dp = READABLE_WIDTH): Modifier = wrapContentWidth(Alignment.Start).widthIn(max = max)

/**
 * A title (or a field) followed by buttons: on one line when there is room; in narrow windows the
 * buttons go below it and wrap, instead of squeezing the title to one letter per line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdaptiveHeader(
    modifier: Modifier = Modifier,
    breakpoint: Dp = 560.dp,
    spacing: Dp = 8.dp,
    /** Receives true in narrow windows (e.g. to use a smaller title). */
    lead: @Composable (narrow: Boolean) -> Unit,
    actions: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val narrow = maxWidth < breakpoint
        if (narrow) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing)) {
                lead(true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing), verticalArrangement = Arrangement.spacedBy(spacing)) { actions() }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                Box(Modifier.weight(1f)) { lead(false) }
                actions()
            }
        }
    }
}

/** Buttons that wrap onto further lines when the window is too narrow for one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrappingRow(modifier: Modifier = Modifier, spacing: Dp = 8.dp, content: @Composable () -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(spacing), verticalArrangement = Arrangement.spacedBy(spacing)) { content() }
}
