package dev.echodesktop.app.ui.screens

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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import dev.echodesktop.app.ui.components.Labeled
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.PlayerController
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

private val ACCENTS = listOf(0xFF7C4DFF, 0xFF2196F3, 0xFF00BCD4, 0xFF4CAF50, 0xFFFFC107, 0xFFFF5722, 0xFFE91E63, 0xFF9E9E9E)
private val QUALITIES = listOf("highest", "medium", "lowest")

@Composable
fun SettingsScreen(container: AppContainer, themeStore: ThemeStore) {
    val scope = rememberCoroutineScope()
    val store = container.settings.app
    val changes by store.changes.collectAsState()
    val theme by themeStore.settings.collectAsState()
    val effects by container.audio.effects.collectAsState()
    @Suppress("UNUSED_EXPRESSION") changes

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(tr("Settings"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Section(tr("Appearance")) {
            Labeled(tr("Theme"), null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { m -> FilterChip(theme.mode == m, onClick = { themeStore.setMode(m) }, label = { Text(tr(m.name)) }) }
                }
            }
            Labeled(tr("Language"), null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val current = store.getString(dev.echodesktop.app.i18n.KEY_LANGUAGE) ?: "system"
                    dev.echodesktop.app.i18n.I18n.languages.forEach { (code, name) ->
                        FilterChip(current == code, onClick = {
                            store.putString(dev.echodesktop.app.i18n.KEY_LANGUAGE, code)
                            dev.echodesktop.app.i18n.I18n.select(code)
                        }, label = { Text(if (code == "system") tr(name) else name) })
                    }
                }
            }
            Labeled(tr("Accent colour"), null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ACCENTS.forEach { argb ->
                        val c = Color(argb)
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(c)
                                .clickable { themeStore.setAccent(c) }
                                .then(if (theme.accent.toArgb() == c.toArgb()) Modifier.background(Color.White.copy(alpha = 0.35f)) else Modifier),
                        )
                    }
                }
            }
            Toggle(tr("Pure black dark theme (AMOLED)"), null, theme.amoled) { themeStore.setAmoled(it) }
            Toggle(tr("Player colours from the cover"), tr("Full-screen player (F11)"), store.getBoolean(dev.echodesktop.app.ui.KEY_DYNAMIC_PLAYER) ?: true) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_DYNAMIC_PLAYER, it)
            }
            Toggle(tr("Animations"), tr("Transitions between pages"), store.getBoolean(dev.echodesktop.app.ui.KEY_ANIMATIONS) ?: true) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_ANIMATIONS, it)
            }
            Toggle(tr("Background gradient"), null, store.getBoolean(dev.echodesktop.app.ui.UiPrefs.KEY_BG_GRADIENT) ?: true) {
                store.putBoolean(dev.echodesktop.app.ui.UiPrefs.KEY_BG_GRADIENT, it)
            }
            Toggle(tr("Scroll bar"), null, store.getBoolean(dev.echodesktop.app.ui.UiPrefs.KEY_SCROLLBAR) ?: true) {
                store.putBoolean(dev.echodesktop.app.ui.UiPrefs.KEY_SCROLLBAR, it)
            }
            Toggle(tr("Big cover"), tr("Larger artwork on album, artist and playlist pages"), store.getBoolean(dev.echodesktop.app.ui.UiPrefs.KEY_BIG_COVER) ?: false) {
                store.putBoolean(dev.echodesktop.app.ui.UiPrefs.KEY_BIG_COVER, it)
            }
            Toggle(tr("Interface colours from the cover"), tr("The accent colour follows the track being played"), store.getBoolean(dev.echodesktop.app.ui.KEY_APP_COLOR_FROM_COVER) ?: false) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_APP_COLOR_FROM_COVER, it)
            }
        }

        Section(tr("Playback")) {
            Labeled(tr("Stream quality"), tr("Preferred quality when a source offers several")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QUALITIES.forEach { q ->
                        FilterChip(store.getString(PlayerController.KEY_QUALITY) == q || (q == "highest" && store.getString(PlayerController.KEY_QUALITY) == null),
                            onClick = { store.putString(PlayerController.KEY_QUALITY, q) }, label = { Text(q) })
                    }
                }
            }
            Toggle(tr("Restore the queue on start"), tr("Resume where you left off"), store.getBoolean(PlayerController.KEY_KEEP_QUEUE) ?: true) {
                store.putBoolean(PlayerController.KEY_KEEP_QUEUE, it)
            }
            Toggle(tr("Start radio when the queue ends"), null, store.getBoolean(PlayerController.KEY_AUTO_RADIO) ?: true) {
                store.putBoolean(PlayerController.KEY_AUTO_RADIO, it)
            }
            Toggle(tr("Stop when the window is closed"), tr("When off, Echo keeps playing in the notification area (tray)"), store.getBoolean(dev.echodesktop.app.KEY_CLOSE_PLAYER) ?: true) {
                store.putBoolean(dev.echodesktop.app.KEY_CLOSE_PLAYER, it)
            }
            Toggle(tr("Show video"), tr("Video of tracks that have one, in the full-window player"), store.getBoolean(dev.echodesktop.app.ui.KEY_SHOW_VIDEO) ?: false) {
                store.putBoolean(dev.echodesktop.app.ui.KEY_SHOW_VIDEO, it)
            }
            Toggle(tr("Play downloaded copies first"), tr("Downloaded tracks are played from disk, also offline"), store.getBoolean(PlayerController.KEY_PREFER_DOWNLOADS) ?: true) {
                store.putBoolean(PlayerController.KEY_PREFER_DOWNLOADS, it)
            }
        }

        Section(tr("Audio effects")) {
            Labeled(tr("Speed: {}", "%.2f×".format(effects.speed)), null) {
                Slider(effects.speed.toFloat(), { container.audio.setEffects(effects.copy(speed = (it * 20).toInt() / 20.0)) }, valueRange = 0.25f..3f, modifier = Modifier.width(260.dp))
            }
            Toggle(tr("Change pitch with speed"), null, effects.pitchWithSpeed) { container.audio.setEffects(effects.copy(pitchWithSpeed = it)) }
            Toggle(tr("Skip silence"), null, effects.skipSilence) { container.audio.setEffects(effects.copy(skipSilence = it)) }
            Labeled(tr("Bass boost: {} dB", effects.bassBoostDb), null) {
                Slider(effects.bassBoostDb.toFloat(), { container.audio.setEffects(effects.copy(bassBoostDb = it.toInt())) },
                    valueRange = 0f..AudioEffects.MAX_GAIN_DB.toFloat(), modifier = Modifier.width(260.dp))
            }
            Toggle(tr("Equalizer"), null, effects.equalizerEnabled) { container.audio.setEffects(effects.copy(equalizerEnabled = it)) }
            if (effects.equalizerEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AudioEffects.EQ_BANDS_HZ.forEachIndexed { i, hz ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
                            Text("${effects.equalizerDb[i]} dB", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                effects.equalizerDb[i].toFloat(),
                                { v -> container.audio.setEffects(effects.copy(equalizerDb = effects.equalizerDb.toMutableList().also { it[i] = v.toInt() })) },
                                valueRange = -AudioEffects.MAX_GAIN_DB.toFloat()..AudioEffects.MAX_GAIN_DB.toFloat(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                OutlinedButton(onClick = { container.audio.setEffects(effects.copy(equalizerDb = List(AudioEffects.EQ_BANDS_HZ.size) { 0 })) }) { Text(tr("Reset equalizer")) }
            }
        }

        Section(tr("Extensions")) {
            Toggle(tr("Check for extension updates"), tr("Regularly, from the extension's update link"), store.getBoolean(dev.echodesktop.app.ExtensionUpdates.KEY_AUTO) ?: true) {
                store.putBoolean(dev.echodesktop.app.ExtensionUpdates.KEY_AUTO, it)
            }
        }

        Section(tr("Data")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                OutlinedButton(onClick = { openFolder(container.paths.logs) }) { Text(tr("Open log folder")) }
                OutlinedButton(onClick = { openFolder(container.paths.root) }) { Text(tr("Open data folder")) }
            }
            var used by remember { mutableStateOf(dev.echodesktop.app.ImageCache.usedBytes()) }
            Labeled(tr("Image cache size"), tr("Cover art kept on disk (applies after a restart)") + " · ${used / (1024 * 1024)} MB") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
            Text(tr("Data folder: {}", container.paths.root), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun openFolder(dir: File) {
    runCatching { dir.mkdirs(); Desktop.getDesktop().open(dir) }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            HorizontalDivider()
            content()
        }
    }
}

@Composable
private fun Toggle(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, onCheckedChange = onChange)
    }
}
