package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.components.readableWidth
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import dev.echodesktop.app.i18n.I18n
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.models.Message
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.AppInfo
import dev.echodesktop.app.ui.ThemeMode
import dev.echodesktop.app.ui.ThemeStore
import dev.echodesktop.app.ui.UiPrefs
import dev.echodesktop.app.ui.components.Labeled
import dev.echodesktop.app.ui.components.LeftToRight
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.PlayerController
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.app.ui.components.sliderKeys
import kotlin.math.roundToInt

private val ACCENTS = listOf(0xFFA7CBFF, 0xFF7C4DFF, 0xFF2196F3, 0xFF00BCD4, 0xFF4CAF50, 0xFFFFC107, 0xFFFF5722, 0xFFE91E63, 0xFF9E9E9E)
private fun qualityLabel(q: dev.echodesktop.core.playback.QualityPreference): String = when (q) {
    dev.echodesktop.core.playback.QualityPreference.Highest -> tr("Max (lossless if available)")
    dev.echodesktop.core.playback.QualityPreference.Lowest, dev.echodesktop.core.playback.QualityPreference.Medium -> tr("Minimum (data saver)")
    else -> "${q.capKbps} kbps"
}

/** The language in use; a click lists the others, each in its own name. */
@Composable
private fun LanguagePicker(current: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun label(code: String, name: String) = if (code == "system") tr(name) else name
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(I18n.languages.firstOrNull { it.first == current }?.let { (code, name) -> label(code, name) } ?: current, maxLines = 1)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
            I18n.languages.forEach { (code, name) ->
                DropdownMenuItem(
                    text = { Text(label(code, name), fontWeight = if (code == current) FontWeight.Bold else null) },
                    onClick = { open = false; onSelect(code) },
                )
            }
        }
    }
}

@Composable
fun SettingsScreen(container: AppContainer, themeStore: ThemeStore, onOpenDiagnostics: () -> Unit) {
    val scope = rememberCoroutineScope()
    val store = container.settings.app
    val changes by store.changes.collectAsState()
    val theme by themeStore.settings.collectAsState()
    val effects by container.audio.effects.collectAsState()
    @Suppress("UNUSED_EXPRESSION") changes

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 28.dp).readableWidth(980.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(tr("Settings"), style = MaterialTheme.typography.headlineMedium)

        Section(tr("Appearance")) {
            Labeled(tr("Theme"), null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { m -> FilterChip(theme.mode == m, onClick = { themeStore.setMode(m) }, label = { Text(tr(m.name)) }) }
                }
            }
            Labeled(tr("Language"), null) {
                LanguagePicker(store.getString(dev.echodesktop.app.i18n.KEY_LANGUAGE) ?: "system") { code ->
                    store.putString(dev.echodesktop.app.i18n.KEY_LANGUAGE, code)
                    dev.echodesktop.app.i18n.I18n.select(code)
                }
            }
            Labeled(tr("Accent color"), null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ACCENTS.forEach { argb ->
                        val c = Color(argb)
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(c)
                                .clickable { themeStore.setAccent(c) }
                                .then(if (!themeStore.followsWindows && theme.accent.toArgb() == c.toArgb()) Modifier.background(Color.White.copy(alpha = 0.35f)) else Modifier),
                        )
                    }
                }
            }
            Labeled(tr("Other color"), tr("Code such as #3F88C5")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    var typed by remember(theme.accent) { mutableStateOf("#%06X".format(theme.accent.toArgb() and 0xFFFFFF)) }
                    LeftToRight {
                        androidx.compose.material3.OutlinedTextField(
                            typed,
                            { text ->
                                typed = text.take(7)
                                ThemeStore.parseColor(typed)?.let { if (it != theme.accent) themeStore.setAccent(it) }
                            },
                            modifier = Modifier.width(130.dp), singleLine = true, isError = ThemeStore.parseColor(typed) == null,
                        )
                    }
                    if (dev.echodesktop.platformwindows.WindowsPlatform.isWindows) {
                        FilterChip(themeStore.followsWindows, onClick = { themeStore.followWindows() }, label = { Text(tr("Windows color")) },
                            modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }
            }
            Toggle(tr("Pure black dark theme (AMOLED)"), null, theme.amoled) { themeStore.setAmoled(it) }
            Toggle(tr("Player colors from the cover"), tr("Full-screen player (F11)"), store.getBoolean(dev.echodesktop.app.ui.KEY_DYNAMIC_PLAYER) ?: true) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_DYNAMIC_PLAYER, it)
            }
            Toggle(tr("Animations"), tr("Transitions between pages"), store.getBoolean(dev.echodesktop.app.ui.KEY_ANIMATIONS) ?: true) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_ANIMATIONS, it)
            }
            Toggle(tr("Background gradient"), null, store.getBoolean(UiPrefs.KEY_BG_GRADIENT) ?: true) {
                store.putBoolean(UiPrefs.KEY_BG_GRADIENT, it)
            }
            Toggle(tr("Scroll bar"), null, store.getBoolean(UiPrefs.KEY_SCROLLBAR) ?: true) {
                store.putBoolean(UiPrefs.KEY_SCROLLBAR, it)
            }
            Toggle(tr("Large artwork"), tr("Larger artwork on album, artist and playlist pages"), store.getBoolean(UiPrefs.KEY_BIG_COVER) ?: false) {
                store.putBoolean(UiPrefs.KEY_BIG_COVER, it)
            }
            Toggle(tr("Interface colors from the cover"), tr("The accent color follows the track being played"), store.getBoolean(dev.echodesktop.app.ui.KEY_APP_COLOR_FROM_COVER) ?: false) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_APP_COLOR_FROM_COVER, it)
            }
        }

        Section(tr("Energy and performance")) {
            Labeled(
                tr("Energy saver"),
                tr("Still vinyl and taskbar icon, visualizer at 10 images per second, player refreshed less often, no page transitions. Sound and screens stay the same. A green \"eco\" badge shows in the top bar while it is on."),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val selected = dev.echodesktop.core.energy.EnergySetting.from(store.getString(dev.echodesktop.core.energy.EnergySetting.SETTINGS_KEY))
                    dev.echodesktop.core.energy.EnergySetting.entries.forEach { option ->
                        val label = when (option) {
                            dev.echodesktop.core.energy.EnergySetting.Off -> tr("Off")
                            dev.echodesktop.core.energy.EnergySetting.On -> tr("Always on")
                            dev.echodesktop.core.energy.EnergySetting.Auto -> tr("Automatic (battery or Windows energy saver)")
                        }
                        FilterChip(selected == option, onClick = { store.putString(dev.echodesktop.core.energy.EnergySetting.SETTINGS_KEY, option.key) },
                            shape = MaterialTheme.shapes.small, label = { Text(label) })
                    }
                }
            }
        }

        Section(tr("Playback")) {
            Labeled(tr("Stream quality"), tr("Highest bitrate allowed when a source offers several; lossless only with Max")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val selected = dev.echodesktop.core.playback.QualityPreference.from(store.getString(PlayerController.KEY_QUALITY))
                    dev.echodesktop.core.playback.QualityPreference.choices.forEach { q ->
                        FilterChip(selected == q, onClick = { store.putString(PlayerController.KEY_QUALITY, q.key) }, shape = MaterialTheme.shapes.small,
                            label = { Text(qualityLabel(q)) })
                    }
                }
            }
            Labeled(tr("Quality on an unlimited connection"), tr("Used instead when Windows does not mark the connection as metered (a phone hotspot often is)")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val stored = store.getString(PlayerController.KEY_UNMETERED_QUALITY)?.takeIf { it != "off" }
                    val selected = stored?.let { dev.echodesktop.core.playback.QualityPreference.from(it) }
                    FilterChip(selected == null, onClick = { store.putString(PlayerController.KEY_UNMETERED_QUALITY, "off") },
                        shape = MaterialTheme.shapes.small, label = { Text(tr("Same quality")) })
                    dev.echodesktop.core.playback.QualityPreference.choices.forEach { q ->
                        FilterChip(selected == q, onClick = { store.putString(PlayerController.KEY_UNMETERED_QUALITY, q.key) }, shape = MaterialTheme.shapes.small,
                            label = { Text(qualityLabel(q)) })
                    }
                }
            }
            Toggle(tr("Restore the queue on startup"), tr("Resume where you left off"), store.getBoolean(PlayerController.KEY_KEEP_QUEUE) ?: true) {
                store.putBoolean(PlayerController.KEY_KEEP_QUEUE, it)
            }
            Toggle(tr("Pause when the headphones are disconnected"), tr("Unplugged or Bluetooth turned off: the music does not go on through the speakers"),
                store.getBoolean(dev.echodesktop.app.KEY_PAUSE_ON_DISCONNECT) ?: true) {
                store.putBoolean(dev.echodesktop.app.KEY_PAUSE_ON_DISCONNECT, it)
            }
            Toggle(tr("Start radio when the queue ends"), null, store.getBoolean(PlayerController.KEY_AUTO_RADIO) ?: true) {
                store.putBoolean(PlayerController.KEY_AUTO_RADIO, it)
            }
            Toggle(tr("Stop when the window is closed"), tr("When off, Echo keeps playing in the notification area (tray)"), store.getBoolean(dev.echodesktop.app.KEY_CLOSE_PLAYER) ?: true) {
                store.putBoolean(dev.echodesktop.app.KEY_CLOSE_PLAYER, it)
            }
            Toggle(
                tr("Instant opening"),
                tr("Echo starts with Windows, hidden in the notification area, and stays ready when the window is closed, so it opens instantly. It uses no CPU while hidden."),
                store.getBoolean(dev.echodesktop.app.KEY_INSTANT_OPEN) ?: true,
            ) { on ->
                store.putBoolean(dev.echodesktop.app.KEY_INSTANT_OPEN, on)
                Thread({
                    dev.echodesktop.platformwindows.AutoStart.set(dev.echodesktop.platformwindows.ProtocolRegistration.launcher(), on)
                }, "autostart").apply { isDaemon = true }.start()
            }
            Toggle(tr("Show video"), tr("Shows the video of tracks that have one in the full-screen player"), store.getBoolean(dev.echodesktop.app.ui.KEY_SHOW_VIDEO) ?: false) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_SHOW_VIDEO, it)
            }
            Toggle(tr("Prefer local files to streaming"), tr("When a track has a local copy (download), it is played from disk instead of being streamed"), store.getBoolean(PlayerController.KEY_PREFER_DOWNLOADS) ?: true) {
                store.putBoolean(PlayerController.KEY_PREFER_DOWNLOADS, it)
            }
        }

        Section(tr("Audio effects")) {
            Labeled(tr("Speed: {}", "%.2f×".format(effects.speed)), null) {
                val setSpeed: (Float) -> Unit = { container.audio.setEffects(effects.copy(speed = (it * 20).roundToInt() / 20.0)) }
                Slider(effects.speed.toFloat(), setSpeed, valueRange = 0.25f..3f,
                    modifier = Modifier.width(260.dp).sliderKeys(effects.speed.toFloat(), 0.25f..3f, 0.05f, setSpeed, bigStep = 0.25f, ownFocus = false))
            }
            Toggle(tr("Change pitch with speed"), null, effects.pitchWithSpeed) { container.audio.setEffects(effects.copy(pitchWithSpeed = it)) }
            Toggle(tr("Skip silence"), null, effects.skipSilence) { container.audio.setEffects(effects.copy(skipSilence = it)) }
            Labeled(tr("Bass boost: {} dB", effects.bassBoostDb), null) {
                val bassRange = 0f..AudioEffects.MAX_GAIN_DB.toFloat()
                val setBass: (Float) -> Unit = { container.audio.setEffects(effects.copy(bassBoostDb = it.roundToInt())) }
                Slider(effects.bassBoostDb.toFloat(), setBass, valueRange = bassRange,
                    modifier = Modifier.width(260.dp).sliderKeys(effects.bassBoostDb.toFloat(), bassRange, 1f, setBass, ownFocus = false))
            }
            Toggle(
                tr("Adapt the bass to each track"),
                tr("Full boost on tracks with little bass, lighter on bass-heavy ones, for a more even sound. The effect changes slowly within a track"),
                effects.adaptiveBass,
            ) { container.audio.setEffects(effects.copy(adaptiveBass = it)) }
            Toggle(tr("Equalizer"), tr("Presets and 10 bands, for everyday listening"), effects.equalizerEnabled) { container.audio.setEffects(effects.copy(equalizerEnabled = it)) }
            if (effects.equalizerEnabled) SimpleEqualizer(effects) { container.audio.setEffects(it) }
            Toggle(
                tr("Waveform visualizer"),
                tr("Live waveform of the sound in the sidebar (uses a little more CPU)"),
                effects.visualizer,
            ) { container.audio.setEffects(effects.copy(visualizer = it)) }
            if (effects.visualizer) {
                val look = remember(changes) { dev.echodesktop.app.ui.components.WaveLook.read(store) }
                // Live preview driven by a synthetic beat, only while this page is shown.
                val start = remember { System.nanoTime() }
                dev.echodesktop.app.ui.components.Waveform(
                    level = {
                        val t = (System.nanoTime() - start) / 1e9
                        (0.55 + 0.3 * kotlin.math.sin(t * 7.3) * kotlin.math.sin(t * 1.1) + 0.15 * kotlin.math.sin(t * 23.0)).toFloat()
                    },
                    playing = true, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(360.dp).height(48.dp), bars = 60, look = look,
                )
                Labeled(tr("Visualizer style"), null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        dev.echodesktop.app.ui.components.WaveStyle.entries.forEach { st ->
                            FilterChip(look.style == st, onClick = { store.putString(dev.echodesktop.app.ui.components.WaveLook.KEY_STYLE, st.name) },
                                label = { Text(tr(st.label)) })
                        }
                    }
                }
                Labeled(tr("Visualizer colors"), null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        dev.echodesktop.app.ui.components.WaveColors.entries.forEach { wc ->
                            FilterChip(look.colors == wc, onClick = { store.putString(dev.echodesktop.app.ui.components.WaveLook.KEY_COLORS, wc.name) },
                                label = { Text(tr(wc.label)) })
                        }
                    }
                }
                if (look.colors == dev.echodesktop.app.ui.components.WaveColors.Fixed) {
                    Labeled(tr("Fixed color"), null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            dev.echodesktop.app.ui.components.WaveLook.SWATCHES.forEach { c ->
                                Box(
                                    Modifier.size(28.dp).clip(CircleShape).background(c)
                                        .clickable { store.putInt(dev.echodesktop.app.ui.components.WaveLook.KEY_FIXED, c.toArgb()) }
                                        .then(if (look.fixed.toArgb() == c.toArgb()) Modifier.background(Color.Black.copy(alpha = 0.35f)) else Modifier),
                                )
                            }
                        }
                    }
                }
            }
        }

        Section(tr("Advanced audio")) {
            Toggle(
                tr("Parametric equalizer (professional)"),
                tr("Custom bands (bell, shelf, filters) with frequency, gain and Q; imports AutoEQ / Equalizer APO files"),
                effects.parametric.enabled,
            ) { container.audio.setEffects(effects.copy(parametric = effects.parametric.copy(enabled = it))) }
            if (effects.parametric.enabled) {
                ParametricEqualizer(effects.parametric, onChange = { container.audio.setEffects(effects.copy(parametric = it)) }) { msg ->
                    scope.launch { container.events.messages.emit(Message(msg)) }
                }
            }
        }

        Section(tr("Extensions")) {
            Toggle(tr("Check for extension updates"), tr("Checks each extension's update link regularly"), store.getBoolean(dev.echodesktop.app.ExtensionUpdates.KEY_AUTO) ?: true) {
                store.putBoolean(dev.echodesktop.app.ExtensionUpdates.KEY_AUTO, it)
            }
        }

        Section(tr("Data")) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val d = FileDialog(null as Frame?, "Export settings", FileDialog.SAVE).apply { file = "echo-settings.json"; isVisible = true }
                    val f = d.files?.firstOrNull() ?: return@OutlinedButton
                    scope.launch {
                        runCatching { f.writeText(store.exportJson()) }
                            .onSuccess { container.events.messages.emit(Message("Settings exported")) }
                            .onFailure { container.events.errors.emit(it) }
                    }
                }) { Text(tr("Export settings")) }
                OutlinedButton(onClick = {
                    val d = FileDialog(null as Frame?, "Import settings", FileDialog.LOAD).apply { isVisible = true }
                    val f = d.files?.firstOrNull() ?: return@OutlinedButton
                    scope.launch {
                        runCatching {
                            require(f.length() <= 4 * 1024 * 1024) { "This file is too large to be a settings file" }
                            store.importJson(f.readText())
                        }.onSuccess { container.events.messages.emit(Message("Settings imported")) }
                            .onFailure { container.events.errors.emit(it) }
                    }
                }) { Text(tr("Import settings")) }
            }
            var kept by remember { mutableStateOf<Long?>(null) }
            LaunchedEffect(Unit) {
                while (true) {
                    kept = withContext(kotlinx.coroutines.Dispatchers.IO) { container.streamCache.usedBytes() }
                    kotlinx.coroutines.delay(CACHE_SIZE_REFRESH_MS)
                }
            }
            Labeled(
                tr("Playback cache size"),
                tr("Tracks already played are read again without being downloaded") + kept?.let { " · ${it / (1024 * 1024)} MB" }.orEmpty(),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fun apply(change: () -> Unit) {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) { change(); kept = container.streamCache.usedBytes() }
                    }
                    val current = dev.echodesktop.app.PlaybackCache.sizeMb(store)
                    dev.echodesktop.app.PlaybackCache.SIZES_MB.forEach { mb ->
                        FilterChip(current == mb, onClick = {
                            store.putInt(dev.echodesktop.app.PlaybackCache.KEY_SIZE, mb)
                            apply { container.streamCache.trim() }
                        }, label = { Text(if (mb == 0) tr("Off") else "$mb MB") })
                    }
                    OutlinedButton(onClick = { apply { container.streamCache.clear() } }) { Text(tr("Clear cache")) }
                }
            }
            var used by remember { mutableStateOf(dev.echodesktop.app.ImageCache.usedBytes()) }
            Labeled(tr("Image cache size"), tr("Cover art kept on disk (applies after a restart)") + " · ${used / (1024 * 1024)} MB") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val current = dev.echodesktop.app.ImageCache.sizeMb(store)
                    dev.echodesktop.app.ImageCache.SIZES_MB.forEach { mb ->
                        FilterChip(current == mb, onClick = { store.putInt(dev.echodesktop.app.ImageCache.KEY_CACHE_SIZE, mb) }, label = { Text("$mb MB") })
                    }
                    OutlinedButton(onClick = {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            dev.echodesktop.app.ImageCache.clear()
                            used = dev.echodesktop.app.ImageCache.usedBytes()
                        }
                    }) { Text(tr("Clear cache")) }
                }
            }
            Text(tr("Accounts and extension settings are encrypted on this computer and are not part of the export."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Section(tr("About")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val about = "${AppInfo.NAME} ${AppInfo.VERSION} · ${System.getProperty("os.name")} ${System.getProperty("os.arch")} · Java ${System.getProperty("java.version")}"
                Text(about)
                OutlinedButton(onClick = {
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(about), null)
                }) { Text(tr("Copy")) }
            }
            Text(tr("Desktop port of Echo (brahmkshatriya/echo). Licensed under the UPL; see LICENSE and NOTICE."), style = MaterialTheme.typography.bodySmall)
        }

        Section(tr("Developer")) {
            val developer = UiPrefs.developerMode(store)
            Toggle(tr("Developer mode"), tr("Shows the technical tools: diagnostics, resource monitor, logs. Their settings stay the same when they are hidden."), developer) {
                store.putBoolean(UiPrefs.KEY_DEVELOPER_MODE, it)
            }
            if (developer) {
                Toggle(tr("Resource monitor"), tr("Processor and memory use of Echo in the top bar; click it for details"),
                    store.getBoolean(UiPrefs.KEY_RESOURCE_MONITOR) ?: true) {
                    store.putBoolean(UiPrefs.KEY_RESOURCE_MONITOR, it)
                }
                Telemetry.backend?.console?.let { TelemetrySwitch(it) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (Telemetry.backend != null) OutlinedButton(onClick = onOpenDiagnostics) { Text(tr("Open the diagnostics")) }
                    OutlinedButton(onClick = { openFolder(container.paths.logs) }) { Text(tr("Open log folder")) }
                    OutlinedButton(onClick = { openFolder(container.paths.root) }) { Text(tr("Open data folder")) }
                }
                Text(tr("Data folder: {}", container.paths.root), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun openFolder(dir: File) {
    runCatching { dir.mkdirs(); Desktop.getDesktop().open(dir) }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

@Composable
private fun Toggle(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title)
            summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, onCheckedChange = onChange)
    }
}

/** How often the size of the playback cache is read again while the settings are open. */
private const val CACHE_SIZE_REFRESH_MS = 3_000L
