package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.TopBarStyle
import dev.echodesktop.app.platform.systemName
import dev.echodesktop.app.platform.setStartsWithSystem
import dev.echodesktop.app.platform.saveFile
import dev.echodesktop.app.platform.pickFile
import dev.echodesktop.app.platform.openFolder
import dev.echodesktop.app.platform.hasSystemAccent
import dev.echodesktop.app.platform.hasDiagnostics
import dev.echodesktop.app.platform.copyText
import dev.echodesktop.app.platform.SYSTEM_ACCENT_LABEL
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.platform.ListeningSetting
import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.LocalAccent
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.components.Loose
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.components.RangeSlider
import dev.echodesktop.app.ui.components.EchoField
import dev.echodesktop.app.ui.components.EchoSwitch
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.ui.components.readableWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import dev.echodesktop.app.i18n.I18n
import androidx.compose.material3.MaterialTheme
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
import dev.echodesktop.core.playback.AdAnswer
import dev.echodesktop.core.playback.AdBreaks
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.PlayerController
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import dev.echodesktop.core.telemetry.Telemetry
import kotlin.math.roundToInt

internal val ACCENTS = listOf(0xFFA7CBFF, 0xFF7C4DFF, 0xFF2196F3, 0xFF00BCD4, 0xFF4CAF50, 0xFFFFC107, 0xFFFF5722, 0xFFE91E63, 0xFF9E9E9E)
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
        SecondaryButton(onClick = { open = true }) {
            Text(I18n.languages.firstOrNull { it.first == current }?.let { (code, name) -> label(code, name) } ?: current, maxLines = 1)
        }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
            I18n.languages.forEach { (code, name) ->
                DropdownMenuItem(
                    text = { MenuText(label(code, name), fontWeight = if (code == current) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { open = false; onSelect(code) },
                )
            }
        }
    }
}

@Composable
fun SettingsScreen(container: AppContainer, themeStore: ThemeStore, onRestart: () -> Unit = {}, onOpenDiagnostics: () -> Unit) {
    val scope = rememberCoroutineScope()
    val store = container.settings.app
    val changes by store.changes.collectAsState()
    val theme by themeStore.settings.collectAsState()
    val effects by container.audio.effects.collectAsState()
    @Suppress("UNUSED_EXPRESSION") changes

    SettingsFrame {
        Section(tr("Appearance"), SettingsPage.Appearance) {
            if (IS_DESKTOP) StyleSetting(container, onRestart)
            IconSetting(container)
            Labeled(tr("Theme"), null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    // Without a blurred cover, "Glass" and "Dark" are the same in Material 3.
                    ThemeMode.entries.filter { !Look.material3 || it != ThemeMode.Glass }.forEach { m ->
                        ChoiceChip(theme.mode == m || Look.material3 && m == ThemeMode.Dark && theme.mode == ThemeMode.Glass, onClick = { themeStore.setMode(m) }, label = { Text(tr(m.name)) })
                    }
                }
            }
            Labeled(tr("Language"), null) {
                LanguagePicker(store.getString(dev.echodesktop.app.i18n.KEY_LANGUAGE) ?: "system") { code ->
                    store.putString(dev.echodesktop.app.i18n.KEY_LANGUAGE, code)
                    dev.echodesktop.app.i18n.I18n.select(code)
                }
            }
            if (Look.material3) PaletteSetting(store, themeStore, theme) else {
            Labeled(tr("Accent color"), null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    var typed by remember(theme.accent) { mutableStateOf("#%06X".format(theme.accent.toArgb() and 0xFFFFFF)) }
                    LeftToRight {
                        EchoField(
                            typed,
                            { text ->
                                typed = text.take(7)
                                ThemeStore.parseColor(typed)?.let { if (it != theme.accent) themeStore.setAccent(it) }
                            },
                            modifier = Modifier.width(130.dp), singleLine = true, isError = ThemeStore.parseColor(typed) == null,
                        )
                    }
                    if (hasSystemAccent) {
                        ChoiceChip(themeStore.followsWindows, onClick = { themeStore.followWindows() }, label = { Text(tr(SYSTEM_ACCENT_LABEL)) },
                            modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }
            }
            }
            Toggle(tr("Pure black dark theme (AMOLED)"), null, theme.amoled) { themeStore.setAmoled(it) }
            if (Look.material3) Toggle(tr("Shaped cover"), tr(if (IS_DESKTOP) "Full-screen player (F11)" else "Full screen"), store.getBoolean(KEY_SHAPED_COVER) ?: true) {
                store.putBoolean(KEY_SHAPED_COVER, it)
            } else Toggle(tr("Player colors from the cover"), tr("Full-screen player (F11)"), store.getBoolean(dev.echodesktop.app.ui.KEY_DYNAMIC_PLAYER) ?: true) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_DYNAMIC_PLAYER, it)
            }
            Toggle(tr("Animations"), tr("Transitions between pages"), store.getBoolean(dev.echodesktop.app.ui.KEY_ANIMATIONS) ?: true) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_ANIMATIONS, it)
            }
            if (!Look.material3) Toggle(tr("Background gradient"), null, store.getBoolean(UiPrefs.KEY_BG_GRADIENT) ?: true) {
                store.putBoolean(UiPrefs.KEY_BG_GRADIENT, it)
            }
            if (IS_DESKTOP) Toggle(tr("Scroll bar"), null, store.getBoolean(UiPrefs.KEY_SCROLLBAR) ?: true) {
                store.putBoolean(UiPrefs.KEY_SCROLLBAR, it)
            }
            Toggle(tr("Large artwork"), tr("Larger artwork on album, artist and playlist pages"), store.getBoolean(UiPrefs.KEY_BIG_COVER) ?: false) {
                store.putBoolean(UiPrefs.KEY_BIG_COVER, it)
            }
            if (!Look.material3) Toggle(tr("Interface colors from the cover"), tr("The accent color follows the track being played"), store.getBoolean(dev.echodesktop.app.ui.KEY_APP_COLOR_FROM_COVER) ?: false) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_APP_COLOR_FROM_COVER, it)
            }
        }

        Section(tr("Energy and performance"), SettingsPage.Energy) {
            Labeled(
                tr("Energy saver"),
                tr("Still vinyl and taskbar icon, visualizer at 10 images per second, player refreshed less often, no page transitions. Sound and screens stay the same. A green \"eco\" badge shows in the top bar while it is on."),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    val selected = dev.echodesktop.core.energy.EnergySetting.from(store.getString(dev.echodesktop.core.energy.EnergySetting.SETTINGS_KEY))
                    dev.echodesktop.core.energy.EnergySetting.entries.forEach { option ->
                        val label = when (option) {
                            dev.echodesktop.core.energy.EnergySetting.Off -> tr("Off")
                            dev.echodesktop.core.energy.EnergySetting.On -> tr("Always on")
                            dev.echodesktop.core.energy.EnergySetting.Auto -> tr("Automatic (battery or Windows energy saver)")
                        }
                        ChoiceChip(selected == option, onClick = { store.putString(dev.echodesktop.core.energy.EnergySetting.SETTINGS_KEY, option.key) }, label = { Text(label) })
                    }
                }
            }
        }

        Section(tr("Playback"), SettingsPage.Playback) {
            Labeled(tr("Stream quality"), tr("Highest bitrate allowed when a source offers several; lossless only with Max")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    val selected = dev.echodesktop.core.playback.QualityPreference.from(store.getString(PlayerController.KEY_QUALITY))
                    dev.echodesktop.core.playback.QualityPreference.choices.forEach { q ->
                        ChoiceChip(selected == q, onClick = { store.putString(PlayerController.KEY_QUALITY, q.key) },
                            label = { Text(qualityLabel(q)) })
                    }
                }
            }
            Labeled(tr("Quality on an unlimited connection"), tr("Used instead when Windows does not mark the connection as metered (a phone hotspot often is)")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    val stored = store.getString(PlayerController.KEY_UNMETERED_QUALITY)?.takeIf { it != "off" }
                    val selected = stored?.let { dev.echodesktop.core.playback.QualityPreference.from(it) }
                    ChoiceChip(selected == null, onClick = { store.putString(PlayerController.KEY_UNMETERED_QUALITY, "off") }, label = { Text(tr("Same quality")) })
                    dev.echodesktop.core.playback.QualityPreference.choices.forEach { q ->
                        ChoiceChip(selected == q, onClick = { store.putString(PlayerController.KEY_UNMETERED_QUALITY, q.key) },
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
            if (IS_DESKTOP) Toggle(tr("Stop when the window is closed"), tr("When off, Echo keeps playing in the notification area (tray)"), store.getBoolean(dev.echodesktop.app.KEY_CLOSE_PLAYER) ?: true) {
                store.putBoolean(dev.echodesktop.app.KEY_CLOSE_PLAYER, it)
            }
            if (IS_DESKTOP) Toggle(
                tr("Instant opening"),
                tr("Echo starts with Windows, hidden in the notification area, and stays ready when the window is closed, so it opens instantly. It uses no CPU while hidden."),
                store.getBoolean(dev.echodesktop.app.KEY_INSTANT_OPEN) ?: true,
            ) { on ->
                store.putBoolean(dev.echodesktop.app.KEY_INSTANT_OPEN, on)
                Thread({ setStartsWithSystem(on) }, "autostart").apply { isDaemon = true }.start()
            }
            Toggle(tr("Show video"), tr("Shows the video of tracks that have one in the full-screen player"), store.getBoolean(dev.echodesktop.app.ui.KEY_SHOW_VIDEO) ?: false) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_SHOW_VIDEO, it)
            }
            ListeningSetting(container)
            Toggle(tr("Prefer local files to streaming"), tr("When a track has a local copy (download), it is played from disk instead of being streamed"), store.getBoolean(PlayerController.KEY_PREFER_DOWNLOADS) ?: true) {
                store.putBoolean(PlayerController.KEY_PREFER_DOWNLOADS, it)
            }
        }

        Section(tr("Audio effects"), SettingsPage.Effects) {
            Labeled(tr("Speed: {}", "%.2f×".format(effects.speed)), null) {
                val setSpeed: (Float) -> Unit = { container.audio.setEffects(effects.copy(speed = (it * 20).roundToInt() / 20.0)) }
                RangeSlider(effects.speed.toFloat(), setSpeed, 0.25f..3f, step = 0.05f, modifier = Modifier.width(260.dp), bigStep = 0.25f)
            }
            Toggle(tr("Change pitch with speed"), null, effects.pitchWithSpeed) { container.audio.setEffects(effects.copy(pitchWithSpeed = it)) }
            Toggle(tr("Skip silence"), null, effects.skipSilence) { container.audio.setEffects(effects.copy(skipSilence = it)) }
            Labeled(tr("Bass boost: {} dB", effects.bassBoostDb), null) {
                val bassRange = 0f..AudioEffects.MAX_GAIN_DB.toFloat()
                val setBass: (Float) -> Unit = { container.audio.setEffects(effects.copy(bassBoostDb = it.roundToInt())) }
                RangeSlider(effects.bassBoostDb.toFloat(), setBass, bassRange, step = 1f, modifier = Modifier.width(260.dp))
            }
            Toggle(
                tr("Adapt the bass to each track"),
                tr("Full boost on tracks with little bass, lighter on bass-heavy ones, for a more even sound. The effect changes slowly within a track"),
                effects.adaptiveBass,
            ) { container.audio.setEffects(effects.copy(adaptiveBass = it)) }
            Toggle(tr("Equalizer"), tr("Presets and 10 bands, for everyday listening"), effects.equalizerEnabled) { container.audio.setEffects(effects.copy(equalizerEnabled = it)) }
            if (effects.equalizerEnabled) Loose { SimpleEqualizer(effects) { container.audio.setEffects(it) } }
            if (!Look.material3) Toggle(
                tr("Waveform visualizer"),
                tr("Live waveform of the sound in the sidebar (uses a little more CPU)"),
                effects.visualizer,
            ) { container.audio.setEffects(effects.copy(visualizer = it)) }
            if (effects.visualizer) {
                val look = remember(changes) { dev.echodesktop.app.ui.components.WaveLook.read(store) }
                // Live preview driven by a synthetic beat, only while this page is shown.
                val start = remember { System.nanoTime() }
                Loose { dev.echodesktop.app.ui.components.Waveform(
                    level = {
                        val t = (System.nanoTime() - start) / 1e9
                        (0.55 + 0.3 * kotlin.math.sin(t * 7.3) * kotlin.math.sin(t * 1.1) + 0.15 * kotlin.math.sin(t * 23.0)).toFloat()
                    },
                    playing = true, color = LocalAccent.current,
                    modifier = Modifier.width(360.dp).height(48.dp), bars = 60, look = look,
                ) }
                Labeled(tr("Visualizer style"), null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                        dev.echodesktop.app.ui.components.WaveStyle.entries.forEach { st ->
                            ChoiceChip(look.style == st, onClick = { store.putString(dev.echodesktop.app.ui.components.WaveLook.KEY_STYLE, st.name) },
                                label = { Text(tr(st.label)) })
                        }
                    }
                }
                Labeled(tr("Visualizer colors"), null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                        dev.echodesktop.app.ui.components.WaveColors.entries.forEach { wc ->
                            ChoiceChip(look.colors == wc, onClick = { store.putString(dev.echodesktop.app.ui.components.WaveLook.KEY_COLORS, wc.name) },
                                label = { Text(tr(wc.label)) })
                        }
                    }
                }
                if (look.colors == dev.echodesktop.app.ui.components.WaveColors.Fixed) {
                    Labeled(tr("Fixed color"), null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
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

        Section(tr("Advanced audio"), SettingsPage.Effects) {
            Toggle(
                tr("Parametric equalizer (professional)"),
                tr("Custom bands (bell, shelf, filters) with frequency, gain and Q; imports AutoEQ / Equalizer APO files"),
                effects.parametric.enabled,
            ) { container.audio.setEffects(effects.copy(parametric = effects.parametric.copy(enabled = it))) }
            if (effects.parametric.enabled) {
                Loose { ParametricEqualizer(effects.parametric, onChange = { container.audio.setEffects(effects.copy(parametric = it)) }) { msg ->
                    scope.launch { container.events.messages.emit(Message(msg)) }
                } }
            }
        }

        Section(tr("Extensions"), SettingsPage.Data) {
            Toggle(tr("Check for extension updates"), tr("Checks each extension's update link regularly"), store.getBoolean(dev.echodesktop.app.ExtensionUpdates.KEY_AUTO) ?: true) {
                store.putBoolean(dev.echodesktop.app.ExtensionUpdates.KEY_AUTO, it)
            }
        }

        Section(tr("Data"), SettingsPage.Data) {
            Loose { FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                SecondaryButton(onClick = {
                    saveFile("Export settings", "echo-settings.json") { f ->
                        val written = runCatching { f.writeText(store.exportJson()) }
                        scope.launch {
                            written.onSuccess { container.events.messages.emit(Message("Settings exported")) }
                                .onFailure { container.events.errors.emit(it) }
                        }
                    }
                }) { Text(tr("Export settings")) }
                SecondaryButton(onClick = {
                    pickFile("Import settings") { f ->
                        val read = runCatching {
                            require(f.length() <= 4 * 1024 * 1024) { "This file is too large to be a settings file" }
                            store.importJson(f.readText())
                        }
                        scope.launch {
                            read.onSuccess { container.events.messages.emit(Message("Settings imported")) }
                                .onFailure { container.events.errors.emit(it) }
                        }
                    }
                }) { Text(tr("Import settings")) }
            } }
            var kept by remember { mutableStateOf<Long?>(null) }
            LaunchedEffect(Unit) {
                while (true) {
                    kept = withContext(kotlinx.coroutines.Dispatchers.IO) { container.streamCache.usedBytes() }
                    kotlinx.coroutines.delay(CACHE_SIZE_REFRESH_MS)
                }
            }
            Labeled(
                tr("Playback cache size"),
                tr("Tracks already played are read again without being downloaded") + kept?.let { " · " + diskSize(it) }.orEmpty(),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    fun apply(change: () -> Unit) {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) { change(); kept = container.streamCache.usedBytes() }
                    }
                    val current = dev.echodesktop.app.PlaybackCache.sizeMb(store)
                    dev.echodesktop.app.PlaybackCache.SIZES_MB.forEach { mb ->
                        ChoiceChip(current == mb, onClick = {
                            store.putInt(dev.echodesktop.app.PlaybackCache.KEY_SIZE, mb)
                            apply { container.streamCache.trim() }
                        }, label = { Text(if (mb == 0) tr("Off") else megabytes(mb)) })
                    }
                    SecondaryButton(onClick = { apply { container.streamCache.clear() } }) { Text(tr("Clear cache")) }
                }
            }
            var used by remember { mutableStateOf(dev.echodesktop.app.ImageCache.usedBytes()) }
            Labeled(tr("Image cache size"), tr("Cover art kept on disk (applies after a restart)") + " · " + diskSize(used)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    val current = dev.echodesktop.app.ImageCache.sizeMb(store)
                    dev.echodesktop.app.ImageCache.SIZES_MB.forEach { mb ->
                        ChoiceChip(current == mb, onClick = { store.putInt(dev.echodesktop.app.ImageCache.KEY_CACHE_SIZE, mb) }, label = { Text(megabytes(mb)) })
                    }
                    SecondaryButton(onClick = {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            dev.echodesktop.app.ImageCache.clear()
                            used = dev.echodesktop.app.ImageCache.usedBytes()
                        }
                    }) { Text(tr("Clear cache")) }
                }
            }
            container.stationCaptions?.let { captions ->
                var languages by remember { mutableStateOf(0L) }
                LaunchedEffect(Unit) { languages = withContext(kotlinx.coroutines.Dispatchers.IO) { captions.parts.keptBytes() } }
                if (languages > 0) Labeled(tr("Subtitles of the stations"), tr("Languages downloaded to write and translate them") + " · ${languages / 1_000_000} MB") {
                    SecondaryButton(onClick = { scope.launch(kotlinx.coroutines.Dispatchers.IO) { captions.removeAll(); languages = captions.parts.keptBytes() } }) { Text(tr("Delete")) }
                }
            }
            Loose { Text(tr("Accounts and extension settings are encrypted on this computer and are not part of the export."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }

        Section(tr("About"), SettingsPage.About) {
            Loose { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val about = "${AppInfo.NAME} ${AppInfo.VERSION} · $systemName"
                Text(about, Modifier.weight(1f, fill = false))
                SecondaryButton(onClick = {
                    copyText(about)
                }) { Text(tr("Copy")) }
            } }
            Loose { Text(tr("Desktop port of Echo (brahmkshatriya/echo). Licensed under the UPL; see LICENSE and NOTICE."), style = MaterialTheme.typography.bodySmall) }
        }

        Section(tr("Developer"), SettingsPage.About) {
            val developer = UiPrefs.developerMode(store)
            Toggle(tr("Developer mode"), tr("Shows the technical tools: diagnostics, resource monitor, logs. Their settings stay the same when they are hidden."), developer) {
                store.putBoolean(UiPrefs.KEY_DEVELOPER_MODE, it)
            }
            if (developer) {
                if (IS_DESKTOP) Toggle(tr("Resource monitor"), tr("Processor and memory use of Echo in the top bar; click it for details"),
                    store.getBoolean(UiPrefs.KEY_RESOURCE_MONITOR) ?: true) {
                    store.putBoolean(UiPrefs.KEY_RESOURCE_MONITOR, it)
                }
                if (!IS_DESKTOP) Labeled(tr("Top bar while scrolling"), tr("At the top of a page, the bar never has a bubble")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                        val bar = TopBarStyle.read(store)
                        TopBarStyle.entries.forEach { s -> ChoiceChip(s == bar, onClick = { store.putString(TopBarStyle.KEY, s.key) }, label = { Text(tr(s.label)) }) }
                    }
                }
                if (IS_DESKTOP) RadioAdvertSettings(store)
                Telemetry.backend?.console?.let { Loose { TelemetrySwitch(it) } }
                Loose { FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    if (hasDiagnostics) SecondaryButton(onClick = onOpenDiagnostics) { Text(tr("Open the diagnostics")) }
                    SecondaryButton(onClick = { openFolder(container.paths.logs) }) { Text(tr("Open log folder")) }
                    SecondaryButton(onClick = { openFolder(container.paths.root) }) { Text(tr("Open data folder")) }
                } }
                Loose { Text(tr("Data folder: {}", container.paths.root), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** Trials: what Echo does of the adverts of a station. */
@Composable
private fun RadioAdvertSettings(store: dev.echodesktop.core.settings.KeyValueStore) {
    Toggle(tr("Radio: lower the adverts that are announced"), tr("Some stations say in their stream when adverts start, above all when you connect"), store.getBoolean(AdBreaks.KEY_ANNOUNCED) ?: true) {
        store.putBoolean(AdBreaks.KEY_ANNOUNCED, it)
    }
    Toggle(tr("Radio: recognize the adverts by their sound"), tr("For the stations that say nothing: Echo listens to them on this computer and lowers what sounds like adverts"), store.getBoolean(AdBreaks.KEY_HEARD) ?: true) {
        store.putBoolean(AdBreaks.KEY_HEARD, it)
    }
    Toggle(tr("Radio: button \"These are adverts\""), tr("For the stations that say nothing: the sound comes back with the next song, after 4 minutes, or at a click"), store.getBoolean(AdBreaks.KEY_BUTTON) ?: true) {
        store.putBoolean(AdBreaks.KEY_BUTTON, it)
    }
    Toggle(tr("Radio: music only"), tr("On the stations that name their songs, lowers what is between two songs: adverts, but hosts and news too"), store.getBoolean(AdBreaks.KEY_SONGS_ONLY) ?: false) {
        store.putBoolean(AdBreaks.KEY_SONGS_ONLY, it)
    }
    Labeled(tr("Radio: during the adverts"), tr("The station stays connected and is back at once")) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
            val answer = AdAnswer.from(store.getString(AdBreaks.KEY_ANSWER))
            for ((choice, label) in listOf(AdAnswer.Lower to "Sound at 10 %", AdAnswer.Music to "A song played lately", AdAnswer.Station to "Another favourite station")) {
                ChoiceChip(answer == choice, onClick = { store.putString(AdBreaks.KEY_ANSWER, choice.key) }, label = { Text(tr(label)) })
            }
        }
    }
}

/** How often the size of the playback cache is read again while the settings are open. */
private const val CACHE_SIZE_REFRESH_MS = 3_000L

/** A round size to choose, in the unit of the language: 2000 MB and not 1.95 GB. */
private fun megabytes(size: Int) = "$size " + diskSize(1_048_576).substringAfterLast(' ')
