package dev.echodesktop.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.monitor.ResourceSample
import dev.echodesktop.app.monitor.ResourceSampler
import dev.echodesktop.core.energy.EnergyReason
import dev.echodesktop.core.playback.EngineDiagnostics
import dev.echodesktop.core.monitor.formatBytes
import dev.echodesktop.core.monitor.formatDuration
import dev.echodesktop.core.monitor.formatPercent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val CpuColor = Color(0xFF7FB2FF)
private val RamColor = Color(0xFFB794F6)
private val NetColor = Color(0xFF5ED3E5)
private val ReadColor = Color(0xFFF2B56B)
private val WriteColor = Color(0xFFF07C7C)
val EcoGreen = Color(0xFF4ADE80)

private fun locale(): Locale = I18n.locale
private fun bytes(v: Long) = formatBytes(v, locale())
private fun percent(v: Float) = formatPercent(v, locale())

/**
 * Echo's resource use in the top bar, in the spirit of the macOS "Stats" menu-bar app: a tiny
 * CPU chart with the CPU and memory figures at a glance, a detailed panel on click.
 * Readings stop while the window is hidden or minimized; see [ResourceSampler] for the cost.
 */
@Composable
fun ResourceMonitor(engineDetails: () -> List<Pair<String, String>>, engineRate: () -> Long?, cacheDir: File, logsDir: File) {
    var open by remember { mutableStateOf(false) }
    var closedAt by remember { mutableStateOf(0L) }
    val uiActive = LocalUiActive.current
    val eco = EnergySaver.active
    LaunchedEffect(uiActive, open, eco) {
        if (!uiActive) return@LaunchedEffect
        withContext(Dispatchers.Default) {
            while (true) {
                runCatching { ResourceSampler.sample(detailed = open, engineDetails = engineDetails, engineRate = engineRate) }
                delay(if (open) 1_000 else if (eco) 5_000 else 2_000)
            }
        }
    }
    val s = ResourceSampler.latest
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(4.dp)
    Box {
        Row(
            Modifier.clip(shape)
                .background(if (hovered || open) colors.surfaceContainerHigh else Color.Transparent)
                .border(1.dp, colors.outlineVariant, shape)
                .hoverable(interaction)
                .clickable(onClickLabel = tr("Resource use")) {
                    // A click on the chip while the panel is open first dismisses it: do not reopen at once.
                    if (System.currentTimeMillis() - closedAt > 250) open = !open
                }
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val cpuPoints = remember(s) { ResourceSampler.cpu.snapshot() }
            AreaChart(cpuPoints, CpuColor, Modifier.width(34.dp).height(18.dp), floor = 0.05f, capacity = 30)
            LeftToRight { StackedMetric("CPU", s?.let { percent(it.cpu.ofMachine) } ?: "–") }
            LeftToRight { StackedMetric("RAM", s?.let { bytes(it.ram) } ?: "–") }
            LeftToRight { NetMetric(s?.sentRate, s?.netRate) }
        }
        if (open) {
            val y = with(LocalDensity.current) { 34.dp.roundToPx() }
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(0, y),
                onDismissRequest = { open = false; closedAt = System.currentTimeMillis() },
                properties = PopupProperties(focusable = true),
            ) {
                DetailPanel(s, cacheDir, logsDir)
            }
        }
    }
}

/** Two-line figure as in Stats: a tiny label above the value. */
@Composable
private fun StackedMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(label, fontSize = 8.sp, lineHeight = 9.sp, fontWeight = FontWeight(600), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(value, fontSize = 11.sp, lineHeight = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/** Network as in Stats: upload on the top line, download below, each with its arrow. */
@Composable
private fun NetMetric(up: Long?, down: Long?) {
    Column(horizontalAlignment = Alignment.End) {
        Text(up?.let { "${bytes(it)}/s ↑" } ?: "– ↑", fontSize = 9.5.sp, lineHeight = 10.5.sp, fontFamily = FontFamily.Monospace, color = WriteColor, maxLines = 1)
        Text(down?.let { "${bytes(it)}/s ↓" } ?: "– ↓", fontSize = 9.5.sp, lineHeight = 10.5.sp, fontFamily = FontFamily.Monospace, color = NetColor, maxLines = 1)
    }
}

/**
 * Filled line chart of [values] (oldest first) scaled to their maximum (at least [floor]),
 * the newest at the right edge; the chart keeps room for [capacity] points.
 */
@Composable
private fun AreaChart(values: FloatArray, color: Color, modifier: Modifier, floor: Float = 0f, capacity: Int = ResourceSampler.HISTORY, minimumIsZero: Boolean = true) {
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val shown = if (values.size > capacity) values.copyOfRange(values.size - capacity, values.size) else values
        val top = maxOf(shown.max(), floor).takeIf { it > 0f } ?: 1f
        val bottom = if (minimumIsZero) 0f else shown.min() * 0.9f
        val span = (top - bottom).takeIf { it > 0f } ?: 1f
        val step = size.width / (capacity - 1).coerceAtLeast(1)
        val startX = size.width - step * (shown.size - 1)
        fun yOf(v: Float) = size.height - (v - bottom) / span * (size.height - 1.5f)
        val line = Path()
        shown.forEachIndexed { i, v ->
            val x = startX + i * step
            if (i == 0) line.moveTo(x, yOf(v)) else line.lineTo(x, yOf(v))
        }
        val area = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(startX, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.45f), color.copy(alpha = 0.05f))))
        drawPath(line, color, style = Stroke(width = 1.2.dp.toPx()))
    }
}

@Composable
private fun DetailPanel(s: ResourceSample?, cacheDir: File, logsDir: File) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    val scope = rememberCoroutineScope()
    var cacheSize by remember { mutableStateOf<Long?>(null) }
    var logsSize by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            cacheSize = folderSize(cacheDir)
            logsSize = folderSize(logsDir)
        }
    }
    Column(
        // Opaque even with the Glass theme, whose surfaces are translucent: text behind would show through.
        Modifier.width(640.dp).heightIn(max = 600.dp).shadow(16.dp, shape).clip(shape)
            .background(colors.background.copy(alpha = 1f)).background(colors.surfaceContainerHigh)
            .border(1.dp, colors.outlineVariant, shape)
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Echo resources"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (s != null) Text(tr("Running for {}", formatDuration(s.uptimeMs)), fontSize = 11.sp, color = colors.onSurfaceVariant)
        }
        if (s == null) {
            Text(tr("Measuring…"), fontSize = 12.sp, color = colors.onSurfaceVariant)
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Section(tr("Processor"), percent(s.cpu.ofMachine), CpuColor) {
                    AreaChart(ResourceSampler.cpu.snapshot(), CpuColor, Modifier.fillMaxWidth().height(40.dp), floor = 0.05f)
                    Kv(tr("Share of one core"), percent(s.cpu.ofOneCore))
                    s.systemCpu?.let { Kv(tr("Whole computer"), percent(it)) }
                    Kv(tr("Logical cores"), Runtime.getRuntime().availableProcessors().toString())
                    val busiest = ResourceSampler.busiestThreads
                    if (busiest.isNotEmpty()) {
                        Text(tr("Busiest threads (share of one core)"), fontSize = 10.5.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        val top = busiest.maxOf { it.share }.coerceAtLeast(0.01f)
                        busiest.forEach { t ->
                            BarRow(if (t.name == ResourceSampler.NATIVE) tr("Native (audio engine, graphics driver)") else t.name, t.share / top, percent(t.share), CpuColor)
                        }
                    }
                }

                Section(tr("Memory"), bytes(s.ram), RamColor) {
                    AreaChart(ResourceSampler.ram.snapshot(), RamColor, Modifier.fillMaxWidth().height(40.dp), minimumIsZero = false)
                    s.workingSet?.let { Kv(tr("In RAM (working set)"), bytes(it)) }
                    s.privateBytes?.let { Kv(tr("Private (committed)"), bytes(it)) }
                    s.peakWorkingSet?.let { Kv(tr("Peak"), bytes(it)) }
                    val heapMax = if (s.heapMax > 0) s.heapMax else s.heapCommitted
                    BarRow(tr("Java heap"), if (heapMax > 0) s.heapUsed.toFloat() / heapMax else 0f, "${bytes(s.heapUsed)} / ${bytes(heapMax)}", RamColor)
                    Kv(tr("Outside the heap (classes, code)"), bytes(s.nonHeap))
                    Kv(tr("Native buffers"), bytes(s.direct))
                    Kv(tr("Garbage collection (last reading)"), tr("{} runs · {} ms", s.gcCount, s.gcMillis))
                    Text(
                        tr("Free unused memory"),
                        fontSize = 12.sp, color = colors.primary,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { scope.launch(Dispatchers.Default) { System.gc() } }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Section(tr("Network"), "↓ ${bytes(s.netRate)}/s  ↑ ${bytes(s.sentRate)}/s", NetColor) {
                    Box(Modifier.fillMaxWidth().height(40.dp)) {
                        AreaChart(ResourceSampler.net.snapshot(), NetColor, Modifier.fillMaxWidth().height(40.dp), floor = 1024f)
                        AreaChart(ResourceSampler.netUp.snapshot(), WriteColor, Modifier.fillMaxWidth().height(40.dp), floor = 1024f)
                    }
                    Kv(tr("Received since launch"), bytes(s.netTotal))
                    Kv(tr("Sent since launch"), bytes(s.sentTotal))
                    Text(tr("Audio streams, pages and covers loaded by Echo; extensions that open their own connections are not counted."),
                        fontSize = 10.sp, color = colors.onSurfaceVariant, lineHeight = 13.sp)
                }

                Section(tr("Disk"), "↓ ${bytes(s.readRate)}/s  ↑ ${bytes(s.writeRate)}/s", ReadColor) {
                    Box(Modifier.fillMaxWidth().height(40.dp)) {
                        AreaChart(ResourceSampler.diskRead.snapshot(), ReadColor, Modifier.fillMaxWidth().height(40.dp), floor = 4096f)
                        AreaChart(ResourceSampler.diskWrite.snapshot(), WriteColor, Modifier.fillMaxWidth().height(40.dp), floor = 4096f)
                    }
                    s.readTotal?.let { Kv(tr("Read since launch"), bytes(it)) }
                    s.writeTotal?.let { Kv(tr("Written since launch"), bytes(it)) }
                    Kv(tr("Cache on disk"), cacheSize?.let { bytes(it) } ?: "…")
                    Kv(tr("Logs"), logsSize?.let { bytes(it) } ?: "…")
                }

                val engine = ResourceSampler.engine
                if (engine.isNotEmpty()) {
                    Section(tr("Playback"), null, colors.primary) {
                        engine.forEach { (label, value) ->
                            val shown = if (label == EngineDiagnostics.DOWNLOAD) value.toLongOrNull()?.let { "${bytes(it)}/s" } ?: value else value
                            Kv(tr(label), shown)
                        }
                    }
                }

                Section(tr("Energy"), null, EcoGreen) {
                    val d = EnergySaver.decision
                    Kv(tr("Energy saver"), if (d.active) tr("On · {}", reasonLabel(d.reason)) else tr("Off · {}", reasonLabel(d.reason)))
                    Kv(tr("Windows efficiency mode"), if (EnergySaver.efficiencyMode) tr("On") else tr("Off"))
                    EnergySaver.power?.let { p ->
                        Kv(tr("Power"), if (p.onBattery) tr("Battery {} %", p.batteryPercent ?: "?") else tr("Mains") + (p.batteryPercent?.let { " · $it %" } ?: ""))
                    }
                    Kv(tr("Rendering"), System.getProperty("skiko.renderApi") ?: "DirectX")
                    Kv(tr("Threads"), s.threads.toString())
                    s.handles?.let { Kv(tr("Handles"), it.toString()) }
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Text(
            tr("Cost of this monitor: {} of one core", percent(ResourceSampler.ownShare)),
            fontSize = 10.sp, color = colors.onSurfaceVariant,
        )
    }
}

private fun reasonLabel(reason: EnergyReason): String = when (reason) {
    EnergyReason.Disabled -> tr("disabled in Settings")
    EnergyReason.Forced -> tr("always on")
    EnergyReason.OnBattery -> tr("on battery")
    EnergyReason.WindowsSaver -> tr("Windows energy saver")
    EnergyReason.OnMains -> tr("on mains power")
}

@Composable
private fun Section(title: String, value: String?, color: Color, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
            Text(title, fontSize = 12.sp, fontWeight = FontWeight(600), modifier = Modifier.weight(1f))
            if (value != null) Text(value, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
        }
        content()
    }
}

@Composable
private fun Kv(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Text(value, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
    }
}

@Composable
private fun BarRow(label: String, fraction: Float, value: String, color: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        Canvas(Modifier.width(70.dp).height(5.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            drawRoundRect(color, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height), cornerRadius = r)
        }
        Text(value, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
    }
}

private fun folderSize(dir: File): Long =
    runCatching { dir.walkTopDown().onFail { _, _ -> }.filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)

/**
 * Green "eco" badge with an elongated battery, shown next to the music source while the
 * energy saver is on. A click opens Settings.
 */
@Composable
fun EcoBadge(onClick: () -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    val battery = EnergySaver.power?.takeIf { it.onBattery }?.batteryPercent
    Row(
        Modifier.clip(shape).background(EcoGreen.copy(alpha = 0.16f)).border(1.dp, EcoGreen.copy(alpha = 0.6f), shape)
            .clickable(onClickLabel = tr("Energy saver"), onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("eco", fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight(700), color = EcoGreen)
        LongBattery(EcoGreen, (battery ?: 100) / 100f, Modifier.width(22.dp).height(10.dp))
    }
}

/** A wide battery outline with its terminal on the right, filled to [level]. */
@Composable
private fun LongBattery(color: Color, level: Float, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = 1.2.dp.toPx()
        val nub = 2.dp.toPx()
        val body = Size(size.width - nub - stroke, size.height - stroke)
        drawRoundRect(color, topLeft = Offset(stroke / 2, stroke / 2), size = body, cornerRadius = CornerRadius(2.5.dp.toPx()), style = Stroke(stroke))
        val inset = stroke + 1.2.dp.toPx()
        val fill = Size((body.width - 2 * inset + stroke) * level.coerceIn(0.08f, 1f), body.height - 2 * inset + stroke)
        drawRoundRect(color, topLeft = Offset(inset, inset), size = fill, cornerRadius = CornerRadius(1.2.dp.toPx()))
        drawRoundRect(color, topLeft = Offset(size.width - nub, size.height * 0.3f), size = Size(nub, size.height * 0.4f), cornerRadius = CornerRadius(1.dp.toPx()))
    }
}
