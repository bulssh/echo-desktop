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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.AppContainer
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
import dev.echodesktop.app.ui.components.Loose
import dev.echodesktop.app.ui.components.Pane
import dev.echodesktop.app.ui.components.VinylArt
import dev.echodesktop.app.ui.components.readableWidth
import dev.echodesktop.app.ui.m3.AppStyle
import dev.echodesktop.app.ui.m3.EchoBlue
import dev.echodesktop.app.ui.m3.FlowerArt
import dev.echodesktop.app.ui.m3.FlowerColours
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.m3.Shapes3
import dev.echodesktop.app.ui.m3.Signs
import dev.echodesktop.app.ui.m3.Springs
import dev.echodesktop.core.settings.KeyValueStore

/** Pages of the settings in the Material 3 look; the other look shows them all one below the other. */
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
    if (!Look.material3) {
        return Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 28.dp).readableWidth(980.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(tr("Settings"), style = MaterialTheme.typography.headlineMedium)
            content()
        }
    }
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

/** Group of settings under a title; in the Material 3 look, shown only on its [page]. */
@Composable
internal fun Section(title: String, page: SettingsPage, content: @Composable () -> Unit) {
    if (Look.material3) {
        if (page != SettingsPage.current) return
        Column(Modifier.fillMaxWidth()) {
            if (title != tr(page.label)) Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
            CompositionLocalProvider(LocalSegments provides true) {
                Column(Modifier.fillMaxWidth().clip(Corners.Card), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 10.dp))
        Pane(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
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

/** Where the colours of the Material 3 look come from. */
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

/** Choice of the look: takes effect, with its icon, once Echo has restarted. */
@Composable
internal fun StyleSetting(container: AppContainer, onRestart: () -> Unit) {
    val store = container.settings.app
    val changes by store.changes.collectAsState()
    val chosen = remember(changes) { Look.chosen(store) }
    Loose {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Style"), fontWeight = FontWeight.Medium)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cards = @Composable { modifier: Modifier ->
                    StyleCard(AppStyle.Light, chosen, modifier) { Look.choose(store, it) }
                    StyleCard(AppStyle.Material3, chosen, modifier) { Look.choose(store, it) }
                }
                if (maxWidth < 520.dp) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { cards(Modifier.fillMaxWidth()) }
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { cards(Modifier.weight(1f)) }
            }
            if (chosen != Look.style) RestartNotice(onRestart)
        }
    }
}

@Composable
private fun RestartNotice(onRestart: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (back, text) = if (Look.material3) colors.tertiaryContainer to colors.onTertiaryContainer else colors.surfaceVariant to colors.onSurface
    CompositionLocalProvider(LocalContentColor provides text) {
        Row(
            Modifier.fillMaxWidth().clip(Corners.Pane).background(back).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr("Changing the style restarts Echo"), fontWeight = FontWeight.Bold)
                Text(tr("The icon changes too. The queue and the position are kept."), style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = onRestart) { Text(tr("Restart")) }
        }
    }
}

/** One look: a small drawing of it, its icon and its name. */
@Composable
private fun StyleCard(style: AppStyle, chosen: AppStyle, modifier: Modifier, onChoose: (AppStyle) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val selected = style == chosen
    val back by animateColorAsState(
        if (Look.material3) (if (selected) colors.primaryContainer else colors.surfaceContainerHigh) else colors.onSurface.copy(alpha = if (selected) 0.16f else 0.05f),
        Springs.effects(),
    )
    val text = if (Look.material3 && selected) colors.onPrimaryContainer else colors.onSurface
    Row(
        modifier.clip(Corners.Card).background(back).then(if (selected && !Look.material3) Modifier.border(1.dp, colors.onSurface.copy(alpha = 0.4f), Corners.Card) else Modifier)
            .selectable(selected, role = Role.RadioButton) { onChoose(style) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (style == AppStyle.Light) LightPreview() else Material3Preview()
        val icon = Modifier.size(32.dp)
        if (style == AppStyle.Light) VinylArt.Draw(icon, 0f, ThemeSettings.DEFAULT_ACCENT) else FlowerArt.Draw(icon, FlowerColours.Echo, 0f)
        Text(style.label, style = MaterialTheme.typography.titleMedium, color = text)
    }
}

/** Blurred cover, tiles and a thin player bar. */
@Composable
private fun LightPreview() = Column(
    Modifier.size(112.dp, 72.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Color(0xFF3A2A4A), Color(0xFF6B3A2E)))).padding(8.dp),
    verticalArrangement = Arrangement.SpaceBetween,
) {
    val wash = Color.White.copy(alpha = 0.18f)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Tile(Modifier.size(20.dp, 40.dp), 5, wash); Tile(Modifier.size(28.dp, 28.dp), 5, wash); Tile(Modifier.size(28.dp, 28.dp), 5, wash)
    }
    Tile(Modifier.fillMaxWidth().height(9.dp), 3, wash)
}

/** Large shapes in flat blues. */
@Composable
private fun Material3Preview() = Row(
    Modifier.size(112.dp, 72.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF00194B)).padding(7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Column(Modifier.width(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { repeat(3) { Tile(Modifier.size(10.dp), 5, if (it == 0) Color(0xFF1E9BFF) else Color(0xFF0B57C2)) } }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF48A3FF)), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 4.dp).size(28.dp).clip(Shapes3.Cookie9).background(Color(0xFF6FE3F5)))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { Tile(Modifier.size(14.dp), 7, Color(0xFF0B57C2)); Tile(Modifier.size(30.dp, 14.dp), 5, Color(0xFF6CB0FF)); Tile(Modifier.size(14.dp), 7, Color(0xFF0B57C2)) }
    }
}

@Composable
private fun Tile(modifier: Modifier, corner: Int, color: Color) = Box(modifier.clip(RoundedCornerShape(corner.dp)).background(color))
