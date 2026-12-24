package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.components.LeftToRight
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.telemetry.TelemetryTable
import java.util.Locale
import kotlin.math.abs

/** Surface shared by the blocks of the diagnostics page. */
@Composable
internal fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/** Buttons side by side: on several lines, or on one scrolling line when room is short ([compact]). */
@Composable
internal fun Strip(compact: Boolean, content: @Composable () -> Unit) {
    if (compact) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { content() }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) { content() }
    }
}

/** One figure with its label. */
@Composable
internal fun Figure(label: String, value: String, modifier: Modifier = Modifier, alert: Boolean = false) {
    Card(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 18.sp, fontWeight = FontWeight(600), maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
}

/** 1234.5 → "1 234", 3.14159 → "3.1". */
internal fun short(value: Float): String =
    if (abs(value) >= 100) String.format(Locale.getDefault(), "%,.0f", value) else String.format(Locale.getDefault(), "%.1f", value)

private fun clock(seconds: Float): String {
    val s = seconds.toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** One metric over the session; the pointer reads a value. [points]: seconds since the launch, value. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SeriesCard(title: String, unit: String, points: List<Pair<Float, Float>>, color: Color, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    var pointer by remember(points) { mutableStateOf<Float?>(null) }
    Card(modifier) {
        val top = points.maxOfOrNull { it.second }?.takeIf { it > 0f } ?: 1f
        val bottom = minOf(0f, points.minOfOrNull { it.second } ?: 0f)
        val from = points.firstOrNull()?.first ?: 0f
        val span = ((points.lastOrNull()?.first ?: 1f) - from).takeIf { it > 0f } ?: 1f
        val read = pointer?.let { p -> points.minByOrNull { abs((it.first - from) / span - p) } }
        Row {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight(600), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    points.isEmpty() -> "–"
                    read != null -> "${clock(read.first)} · ${short(read.second)} $unit"
                    else -> tr("average {} · max {}", short(points.map { it.second }.average().toFloat()), short(points.maxOf { it.second })) + " $unit"
                },
                fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = if (read != null) color else muted, maxLines = 1,
            )
        }
        LeftToRight {
            Column {
                Canvas(
                    Modifier.fillMaxWidth().height(92.dp)
                        .onPointerEvent(PointerEventType.Move) { e -> pointer = e.changes.firstOrNull()?.let { (it.position.x / size.width).coerceIn(0f, 1f) } }
                        .onPointerEvent(PointerEventType.Exit) { pointer = null },
                ) {
                    listOf(0f, 0.5f, 1f).forEach { y -> drawLine(grid, Offset(0f, y * size.height), Offset(size.width, y * size.height), 1f) }
                    if (points.size < 2) return@Canvas
                    fun at(p: Pair<Float, Float>) = Offset((p.first - from) / span * size.width, size.height - (p.second - bottom) / (top - bottom) * (size.height - 2f))
                    val line = Path()
                    points.forEachIndexed { i, p -> at(p).let { if (i == 0) line.moveTo(it.x, it.y) else line.lineTo(it.x, it.y) } }
                    val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                    drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.32f), color.copy(alpha = 0.03f))))
                    drawPath(line, color, style = Stroke(1.5.dp.toPx()))
                    read?.let { drawLine(muted, Offset(at(it).x, 0f), Offset(at(it).x, size.height), 1f); drawCircle(color, 3.5.dp.toPx(), at(it)) }
                }
                Row {
                    Text(clock(from), fontSize = 10.sp, color = muted, modifier = Modifier.weight(1f))
                    Text(clock(from + span), fontSize = 10.sp, color = muted)
                }
            }
        }
    }
}

private const val CHAR_WIDTH = 7
private const val MAX_CHARS = 44
private const val SAMPLE_ROWS = 60

/** Any query result, scrolling both ways; the text can be selected. */
@Composable
internal fun DataTable(table: TelemetryTable, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    if (table.rows.isEmpty()) {
        Text(tr("Nothing recorded yet"), color = colors.onSurfaceVariant, modifier = modifier.padding(14.dp))
        return
    }
    val widths = remember(table) {
        table.columns.mapIndexed { i, name ->
            val longest = maxOf(name.length, table.rows.take(SAMPLE_ROWS).maxOf { it[i]?.length ?: 0 })
            (longest.coerceAtMost(MAX_CHARS) * CHAR_WIDTH + 22).dp
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Box(modifier.clip(shape).background(colors.surfaceContainer).border(1.dp, colors.outlineVariant, shape).horizontalScroll(rememberScrollState())) {
        SelectionContainer {
            Column(Modifier.fillMaxHeight()) {
                Row(Modifier.background(colors.surfaceContainerHighest)) {
                    table.columns.forEachIndexed { i, name -> Cell(name, widths[i], colors.onSurfaceVariant, FontWeight(650)) }
                }
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(table.rows) { _, row ->
                        Row { row.forEachIndexed { i, value -> Cell(value ?: "", widths[i], colors.onSurface) } }
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Cell(text: String, width: androidx.compose.ui.unit.Dp, color: Color, weight: FontWeight = FontWeight.Normal) {
    Text(
        text.replace('\n', ' '), fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, fontWeight = weight, color = color, maxLines = 1,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.width(width).padding(horizontal = 9.dp, vertical = 6.dp),
    )
}
