package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.ui.components.LineIcons
import androidx.compose.runtime.key
import androidx.compose.runtime.compositionLocalOf
import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.ui.pageRoom
import dev.echodesktop.app.platform.hasSystemAccent
import dev.echodesktop.app.platform.SYSTEM_ACCENT_LABEL
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.KEY_APP_COLOR_FROM_COVER
import dev.echodesktop.app.ui.ThemeSettings
import dev.echodesktop.app.ui.ThemeStore
import dev.echodesktop.app.ui.components.ChoiceChip
import dev.echodesktop.app.ui.components.ChoiceGap
import dev.echodesktop.app.ui.components.EchoField
import dev.echodesktop.app.ui.components.EchoSwitch
import dev.echodesktop.app.ui.components.Labeled
import dev.echodesktop.app.ui.components.LeftToRight
import dev.echodesktop.app.ui.components.LocalSegments
import dev.echodesktop.app.ui.components.readableWidth
import dev.echodesktop.app.ui.m3.EchoBlue
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.core.settings.KeyValueStore

/** Pages of the settings. */
enum class SettingsPage(val label: String, val icon: () -> ImageVector) {
    Appearance("Appearance", { Signs.Palette }), Energy("Energy", { Signs.Bolt }), Playback("Playback", { Signs.Play }),
    Effects("Audio effects", { Signs.Tune }), Data("Data", { Signs.Storage }), About("About", { Signs.Info });

    companion object {
        /** Page on screen, kept while Echo runs. */
        var current by mutableStateOf(Appearance)
    }
}

/** On a phone the settings are a list of pages, opened one at a time. */
object PhoneSettings {
    var open by mutableStateOf(false)
}

/** The extensions are one of the settings of a phone, which has no other button for them. */
val LocalOpenExtensions = compositionLocalOf<() -> Unit> { {} }

/** Cookie shape of the cover in the full-screen player (Material 3). */
const val KEY_SHAPED_COVER = "shaped_cover"

/** Title and layout of the whole settings page around its sections. */
@Composable
internal fun SettingsFrame(content: @Composable () -> Unit) {
    if (!IS_DESKTOP) return PhoneFrame(content)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val page = SettingsPage.current
        val wide = maxWidth >= 760.dp
        val tight = maxWidth < 480.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) Column(Modifier.width(248.dp).verticalScroll(rememberScrollState()).pageRoom().padding(start = 16.dp, top = 28.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("Settings"), Modifier.padding(start = 20.dp, bottom = 16.dp), style = MaterialTheme.typography.headlineSmall)
                SettingsPage.entries.forEach { PageEntry(it, it == page) { SettingsPage.current = it } }
            }
            // A new scroll position for each page.
            Column(
                Modifier.weight(1f).verticalScroll(remember(page) { androidx.compose.foundation.ScrollState(0) }).pageRoom()
                    .padding(horizontal = if (tight) 12.dp else 28.dp, vertical = 24.dp).readableWidth(900.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (!wide) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    SettingsPage.entries.forEach { ChoiceChip(it == page, { SettingsPage.current = it }, { Text(tr(it.label), maxLines = 1) }) }
                }
                Text(tr(page.label), style = if (tight) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium)
                content()
            }
        }
    }
}

@Composable
private fun PhoneFrame(content: @Composable () -> Unit) {
    // Another scroll position for the list and for each page.
    key(PhoneSettings.open, SettingsPage.current) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageRoom().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp).readableWidth(900.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(tr(if (PhoneSettings.open) SettingsPage.current.label else "Settings"), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.headlineLarge)
            if (PhoneSettings.open) return@Column content()
            val extensions = LocalOpenExtensions.current
            Column(Modifier.fillMaxWidth().clip(Corners.Card), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PhoneEntry(LineIcons.Puzzle, tr("Extensions"), extensions)
                SettingsPage.entries.forEach { page -> PhoneEntry(page.icon(), tr(page.label)) { SettingsPage.current = page; PhoneSettings.open = true } }
            }
        }
    }
}

@Composable
private fun PhoneEntry(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainer).clickable(onClick = onClick).heightIn(min = 68.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(40.dp).clip(Corners.Pill).background(colors.secondaryContainer), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = colors.onSecondaryContainer) }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        Icon(LineIcons.Right, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun PageEntry(page: SettingsPage, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val back by animateColorAsState(if (selected) colors.secondaryContainer else colors.surfaceContainerHigh.copy(alpha = if (hovered) 1f else 0f), Springs.effects())
    val text = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(Corners.Pill).background(back).hoverable(interaction)
            .selectable(selected, interaction, null, role = Role.Tab, onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(page.icon(), null, Modifier.size(22.dp), tint = text)
        Text(tr(page.label), style = MaterialTheme.typography.labelLarge, color = text)
    }
}

/** Group of settings under a title, shown only on its [page]. */
@Composable
internal fun Section(title: String, page: SettingsPage, content: @Composable () -> Unit) {
    if (page != SettingsPage.current) return
    Column(Modifier.fillMaxWidth()) {
        if (title != tr(page.label)) Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        CompositionLocalProvider(LocalSegments provides true) {
            Column(Modifier.fillMaxWidth().clip(Corners.Card), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
        }
    }
}

@Composable
internal fun Toggle(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val row = if (LocalSegments.current) {
        val colors = MaterialTheme.colorScheme
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainer).clickable { onChange(!checked) }
            .heightIn(min = 68.dp).padding(horizontal = 20.dp, vertical = 10.dp)
    } else {
        Modifier.fillMaxWidth().clip(Corners.Item).clickable { onChange(!checked) }.heightIn(min = 48.dp)
    }
    Row(row, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title)
            summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        EchoSwitch(checked, onCheckedChange = onChange)
    }
}

/** Where the colours come from. */
@Composable
internal fun PaletteSetting(store: KeyValueStore, themeStore: ThemeStore, theme: ThemeSettings) {
    val fromCover = store.getBoolean(KEY_APP_COLOR_FROM_COVER) ?: false
    val own = theme.accent == ThemeSettings.DEFAULT_ACCENT || theme.accent == EchoBlue
    var picking by remember { mutableStateOf(false) }
    val other = !fromCover && !themeStore.followsWindows && (picking || !own)
    fun use(change: () -> Unit) { picking = false; store.putBoolean(KEY_APP_COLOR_FROM_COVER, false); change() }
    Labeled(tr("Accent color"), if (fromCover) tr("The accent color follows the track being played") else null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
            ChoiceChip(!fromCover && !themeStore.followsWindows && !other, { use { themeStore.setAccent(ThemeSettings.DEFAULT_ACCENT) } }, { Text("Echo") })
            ChoiceChip(fromCover, { picking = false; store.putBoolean(KEY_APP_COLOR_FROM_COVER, true) }, { Text(tr("Cover color")) })
            if (hasSystemAccent) ChoiceChip(!fromCover && themeStore.followsWindows, { use(themeStore::followWindows) }, { Text(tr(SYSTEM_ACCENT_LABEL)) })
            ChoiceChip(other, { use { if (themeStore.followsWindows) themeStore.setAccent(ThemeSettings.DEFAULT_ACCENT) }; picking = true }, { Text(tr("Other color")) })
        }
    }
    if (other) Labeled(tr("Other color"), tr("Code such as #3F88C5")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ACCENTS.drop(1).forEach { argb ->
                    val c = Color(argb)
                    val chosen = theme.accent.toArgb() == c.toArgb()
                    Box(
                        Modifier.size(40.dp).clip(if (chosen) Shapes3.Cookie9 else CircleShape).background(c).clickable { themeStore.setAccent(c) },
                        contentAlignment = Alignment.Center,
                    ) { if (chosen) Icon(dev.echodesktop.app.ui.components.LineIcons.Check, null, Modifier.size(20.dp), tint = Color.Black) }
                }
            }
            var typed by remember(theme.accent) { mutableStateOf("#%06X".format(theme.accent.toArgb() and 0xFFFFFF)) }
            LeftToRight {
                EchoField(
                    typed,
                    { text ->
                        typed = text.take(7)
                        ThemeStore.parseColor(typed)?.let { if (it != theme.accent) themeStore.setAccent(it) }
                    },
                    modifier = Modifier.width(150.dp), singleLine = true, isError = ThemeStore.parseColor(typed) == null,
                )
            }
        }
    }
}

