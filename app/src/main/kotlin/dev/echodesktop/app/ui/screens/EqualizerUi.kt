package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.platform.saveFile
import dev.echodesktop.app.platform.pickFile
import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.pane
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.components.RangeSlider
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.EchoField
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.ui.components.LeftToRight
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.i18n.trCount
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.EqBand
import dev.echodesktop.core.playback.EqFilterType
import dev.echodesktop.core.playback.ParametricEq
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import dev.echodesktop.app.ui.components.sliderKeys

/** Ready-made curves of the simple equalizer (dB for 31 Hz … 16 kHz). */
private val PRESETS = listOf(
    "Flat" to listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
    "Bass boost" to listOf(6, 5, 4, 2, 0, 0, 0, 0, 0, 0),
    "Treble boost" to listOf(0, 0, 0, 0, 0, 1, 2, 4, 5, 6),
    "Vocal" to listOf(-2, -2, -1, 1, 3, 4, 3, 1, 0, -1),
    "Rock" to listOf(4, 3, 2, 0, -1, -1, 1, 2, 3, 4),
    "Pop" to listOf(-1, 1, 3, 4, 3, 0, -1, -1, 1, 2),
    "Electronic" to listOf(5, 4, 2, 0, -2, 1, 0, 2, 4, 5),
    "Classical" to listOf(3, 2, 1, 0, 0, 0, -1, 1, 2, 3),
    "Jazz" to listOf(3, 2, 1, 2, -1, -1, 0, 1, 2, 3),
    "Loudness" to listOf(5, 4, 1, 0, -1, 0, -1, 1, 4, 5),
)

/** Simple 10-band equalizer for everyone: presets and vertical sliders. */
@Composable
fun SimpleEqualizer(effects: AudioEffects, onChange: (AudioEffects) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PRESETS.forEach { (name, gains) ->
                ChoiceChip(effects.equalizerDb == gains, onClick = { onChange(effects.copy(equalizerDb = gains)) },
                    label = { Text(tr(name)) })
            }
        }
        LeftToRight {
            val band = @Composable { i: Int, hz: Int, place: Modifier ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = place) {
                    val db = effects.equalizerDb[i]
                    Text((if (db > 0) "+" else "") + if (IS_DESKTOP) "$db dB" else "$db", fontSize = TextSize.Small, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    VerticalGainSlider(
                        db.toFloat(), AudioEffects.MAX_GAIN_DB.toFloat(),
                        onChange = { v -> onChange(effects.copy(equalizerDb = effects.equalizerDb.toMutableList().also { it[i] = v.roundToInt() })) },
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                    Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", fontSize = TextSize.Small, fontWeight = null, maxLines = 1)
                }
            }
            if (IS_DESKTOP) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AudioEffects.EQ_BANDS_HZ.forEachIndexed { i, hz -> band(i, hz, Modifier.width(46.dp)) }
            } else Row(Modifier.fillMaxWidth()) {
                // All the bands side by side: a curve cannot be read on two lines.
                AudioEffects.EQ_BANDS_HZ.forEachIndexed { i, hz -> band(i, hz, Modifier.weight(1f)) }
            }
        }
    }
}

/** Vertical fader (−[range] … +[range] dB): drag, click, mouse wheel or arrow keys (1 dB); double-click resets to 0. */
@Composable
fun VerticalGainSlider(value: Float, range: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    fun fromY(y: Float, height: Float) = ((1f - (y / height).coerceIn(0f, 1f)) * 2f - 1f) * range
    Canvas(
        modifier.sliderKeys(value, -range..range, 1f, { change(it) })
            // Same drawing on a phone, but the finger may land anywhere in the column.
            .then(if (IS_DESKTOP) Modifier.width(30.dp) else Modifier.fillMaxWidth()).height(150.dp)
            .pointerInput(range) {
                detectTapGestures(
                    onDoubleTap = { change(0f) },
                    onTap = { change(fromY(it.y, size.height.toFloat())) },
                )
            }
            .pointerInput(range) {
                if (IS_DESKTOP) detectVerticalDragGestures { c, _ -> change(fromY(c.position.y, size.height.toFloat())) }
                else {
                    // The band moves from where it is: the finger does not have to aim at the knob.
                    var moved = 0f
                    detectVerticalDragGestures(onDragStart = { moved = current }) { c, dy ->
                        c.consume()
                        moved = (moved - dy / size.height * 2 * range).coerceIn(-range, range)
                        change(moved)
                    }
                }
            }
            .pointerInput(range) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Scroll) {
                            val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            if (dy != 0f) change((current - dy).coerceIn(-range, range))
                        }
                    }
                }
            },
    ) {
        val cx = size.width / 2
        val y = (1f - (current / range + 1f) / 2f) * size.height
        val zero = size.height / 2
        drawLine(colors.outline, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 3.dp.toPx())
        drawLine(colors.onSurfaceVariant.copy(alpha = 0.5f), Offset(cx - 8.dp.toPx(), zero), Offset(cx + 8.dp.toPx(), zero), strokeWidth = 1.dp.toPx())
        drawLine(colors.primary, Offset(cx, zero), Offset(cx, y), strokeWidth = 3.dp.toPx())
        drawCircle(colors.secondary, radius = 7.dp.toPx(), center = Offset(cx, y))
    }
}

/** Professional parametric equalizer: frequency response, preamp, free bands, AutoEQ import/export. */
@Composable
fun ParametricEqualizer(eq: ParametricEq, onChange: (ParametricEq) -> Unit, onMessage: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ResponseCurve(eq, Modifier.fillMaxWidth().height(190.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Preamp"), modifier = Modifier.width(90.dp))
            val preampRange = -EqBand.MAX_GAIN.toFloat()..EqBand.MAX_GAIN.toFloat()
            val setPreamp: (Float) -> Unit = { onChange(eq.copy(preampDb = (it * 10).roundToInt() / 10.0)) }
            RangeSlider(eq.preampDb.toFloat(), setPreamp, preampRange, step = 0.5f, modifier = Modifier.width(260.dp))
            Text(String.format(Locale.ROOT, "%+.1f dB", eq.preampDb), fontSize = TextSize.Small)
        }
        eq.bands.forEachIndexed { i, band ->
            BandRow(i, band,
                onChange = { b -> onChange(eq.copy(bands = eq.bands.toMutableList().also { it[i] = b.sanitized() })) },
                onRemove = { onChange(eq.copy(bands = eq.bands.toMutableList().also { it.removeAt(i) })) },
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(
                onClick = { onChange(eq.copy(bands = eq.bands + EqBand())) },
                enabled = eq.bands.size < ParametricEq.MAX_BANDS,
            ) { Text(tr("Add a band")) }
            SecondaryButton(onClick = { onChange(ParametricEq(eq.enabled)) }) { Text(tr("Reset")) }
            SecondaryButton(onClick = {
                pickFile(tr("Import an AutoEQ / Equalizer APO file")) { f ->
                    runCatching {
                        require(f.length() <= 256 * 1024) { "File too large" }
                        ParametricEq.parseApo(f.readText(), eq.enabled)
                    }.onSuccess { onChange(it); onMessage(trCount(it.bands.size, "{} band imported", "{} bands imported")) }
                        .onFailure { onMessage(tr("This file could not be read")) }
                }
            }) { Text(tr("Import (AutoEQ / APO)")) }
            SecondaryButton(onClick = {
                saveFile(tr("Export"), "ParametricEQ.txt") { f ->
                    runCatching { f.writeText(eq.toApo()) }.onSuccess { onMessage(tr("Equalizer exported")) }
                }
            }) { Text(tr("Export")) }
        }
    }
}

@Composable
private fun BandRow(index: Int, band: EqBand, onChange: (EqBand) -> Unit, onRemove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth().clip(Corners.Item).background(colors.pane).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(band.enabled, onCheckedChange = { onChange(band.copy(enabled = it)) })
        Box(Modifier.size(10.dp).clip(Corners.Pill).background(bandColor(index)))
        var open by remember { mutableStateOf(false) }
        Box {
            TextButton(onClick = { open = true }, modifier = Modifier.width(150.dp)) { Text(tr(typeLabel(band.type))) }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                EqFilterType.entries.forEach { t ->
                    DropdownMenuItem(text = { MenuText(tr(typeLabel(t))) }, onClick = { open = false; onChange(band.copy(type = t)) })
                }
            }
        }
        NumberField(tr("Frequency (Hz)"), band.frequencyHz, 120) { onChange(band.copy(frequencyHz = it)) }
        NumberField(tr("Gain (dB)"), band.gainDb, 100, enabled = band.type.hasGain) { onChange(band.copy(gainDb = it)) }
        NumberField("Q", band.q, 80) { onChange(band.copy(q = it)) }
        RoundButton(LineIcons.Close, tr("Remove"), size = 32.dp, iconSize = 16.dp, onClick = onRemove)
    }
}

private fun typeLabel(t: EqFilterType) = when (t) {
    EqFilterType.Peak -> "Peak (bell)"
    EqFilterType.LowShelf -> "Low shelf"
    EqFilterType.HighShelf -> "High shelf"
    EqFilterType.LowPass -> "Low pass"
    EqFilterType.HighPass -> "High pass"
    EqFilterType.Notch -> "Notch"
}

/** Numeric field that keeps the typed text and applies it once it is a valid number. */
@Composable
private fun NumberField(label: String, value: Double, widthDp: Int, enabled: Boolean = true, onValue: (Double) -> Unit) {
    var text by remember { mutableStateOf(format(value)) }
    LaunchedEffect(value) { if (text.replace(',', '.').toDoubleOrNull() != value) text = format(value) }
    EchoField(
        value = text,
        onValueChange = { t ->
            if (t.length <= 10) {
                text = t
                t.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }?.let(onValue)
            }
        },
        label = { Text(label, fontSize = TextSize.Small) },
        singleLine = true,
        enabled = enabled,
        textStyle = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.End),
        modifier = Modifier.width(widthDp.dp),
    )
}

private fun format(v: Double) = String.format(Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.')

private val BAND_COLORS = listOf(
    Color(0xFFA7CBFF), Color(0xFF8BD5A7), Color(0xFFF0C27B), Color(0xFFFFA5A5), Color(0xFFC9A7FF), Color(0xFF7FDBE0),
)

private fun bandColor(i: Int) = BAND_COLORS[i % BAND_COLORS.size]

private const val MIN_DB = -24.0
private const val MAX_DB = 24.0

/** Total frequency response (20 Hz – 20 kHz, logarithmic) with a dot on each band. */
@Composable
private fun ResponseCurve(eq: ParametricEq, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.clip(Corners.Item).background(colors.pane)) {
        val lo = log10(EqBand.MIN_HZ)
        val hi = log10(EqBand.MAX_HZ)
        fun x(hz: Double) = ((log10(hz) - lo) / (hi - lo) * size.width).toFloat()
        fun y(db: Double) = ((MAX_DB - db.coerceIn(MIN_DB, MAX_DB)) / (MAX_DB - MIN_DB) * size.height).toFloat()
        val grid = colors.outlineVariant
        listOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0).forEach { hz ->
            drawLine(grid, Offset(x(hz), 0f), Offset(x(hz), size.height), strokeWidth = 1f)
        }
        listOf(-18.0, -12.0, -6.0, 6.0, 12.0, 18.0).forEach { db -> drawLine(grid, Offset(0f, y(db)), Offset(size.width, y(db)), strokeWidth = 1f) }
        drawLine(colors.onSurfaceVariant.copy(alpha = 0.6f), Offset(0f, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 1.5f)
        val points = 240
        val path = Path()
        for (i in 0..points) {
            val hz = 10.0.pow(lo + (hi - lo) * i / points)
            val px = x(hz)
            val py = y(if (eq.enabled) eq.responseDb(hz) else 0.0)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(path, if (eq.enabled) colors.primary else colors.onSurfaceVariant, style = Stroke(width = 2.dp.toPx()))
        eq.bands.forEachIndexed { i, b ->
            if (b.enabled) {
                val c = Offset(x(b.frequencyHz), y(if (eq.enabled) eq.responseDb(b.frequencyHz) else 0.0))
                drawCircle(bandColor(i), radius = 5.dp.toPx(), center = c)
            }
        }
    }
}
