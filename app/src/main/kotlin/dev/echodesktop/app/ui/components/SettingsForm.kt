package dev.echodesktop.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.echodesktop.app.ui.components.RangeSlider
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.platform.pickFolder
import dev.echodesktop.app.ui.Corners

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.SettingCategory
import dev.brahmkshatriya.echo.common.settings.SettingItem
import dev.brahmkshatriya.echo.common.settings.SettingList
import dev.brahmkshatriya.echo.common.settings.SettingMultipleChoice
import dev.brahmkshatriya.echo.common.settings.SettingOnClick
import dev.brahmkshatriya.echo.common.settings.SettingSlider
import dev.brahmkshatriya.echo.common.settings.SettingSwitch
import dev.brahmkshatriya.echo.common.settings.SettingTextInput
import dev.brahmkshatriya.echo.common.settings.Settings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Renders the settings declared by an extension, bound to its [Settings] store. */
@Composable
fun SettingsForm(
    items: List<Setting>, store: Settings, onChanged: (String) -> Unit, onError: (Throwable) -> Unit,
    /** Key of a text that holds folders, separated by ";": they are listed, and added with the dialog of the system. */
    foldersKey: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach {
            if (it is SettingTextInput && it.key == foldersKey) FolderSetting(it, store, onChanged) else SettingRow(it, store, onChanged, onError)
        }
    }
}

private const val MANY_CHOICES = 12

/** One choice among many: a button with the name of the [current] value, which opens the list of the others (value to name). */
@Composable
fun MenuPicker(entries: List<Pair<String, String>>, current: String?, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SecondaryButton(onClick = { open = true }) { Text(entries.find { it.first == current }?.second ?: current.orEmpty(), maxLines = 1) }
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
            entries.forEach { (value, name) ->
                DropdownMenuItem(
                    text = { MenuText(name, fontWeight = if (value == current) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { open = false; onSelect(value) },
                )
            }
        }
    }
}

/** The folders of [text], as they are saved. */
internal fun folderList(text: String): List<String> = text.split(';').map { it.trim() }.filter { it.isNotEmpty() }

@Composable
private fun FolderSetting(setting: SettingTextInput, store: Settings, onChanged: (String) -> Unit) {
    var folders by remember { mutableStateOf(folderList(store.getString(setting.key) ?: setting.defaultValue.orEmpty())) }
    fun save(list: List<String>) {
        folders = list
        store.putString(setting.key, list.joinToString(";"))
        onChanged(setting.key)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(setting.title, fontWeight = FontWeight.Medium)
        folders.forEach { folder ->
            Row(
                Modifier.fillMaxWidth().clip(Corners.Item).background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(folder, Modifier.weight(1f))
                RoundButton(LineIcons.Close, tr("Remove")) { save(folders - folder) }
            }
        }
        SecondaryButton(onClick = { pickFolder(tr("Choose a music folder")) { save((folders + it.path).distinct()) } }) { Text(tr("Add a folder")) }
    }
}

@Composable
private fun SettingRow(setting: Setting, store: Settings, onChanged: (String) -> Unit, onError: (Throwable) -> Unit) {
    val scope = rememberCoroutineScope()
    when (setting) {
        is SettingCategory -> Column(Modifier.padding(top = 8.dp)) {
            Text(setting.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            SettingsForm(setting.items, store, onChanged, onError)
        }
        is SettingItem -> Labeled(setting.title, setting.summary) {}
        is SettingSwitch -> {
            var value by remember { mutableStateOf(store.getBoolean(setting.key) ?: setting.defaultValue) }
            Labeled(setting.title, setting.summary) {
                EchoSwitch(value, onCheckedChange = { value = it; store.putBoolean(setting.key, it); onChanged(setting.key) })
            }
        }
        is SettingTextInput -> {
            var value by remember { mutableStateOf(store.getString(setting.key) ?: setting.defaultValue.orEmpty()) }
            Column {
                Text(setting.title, fontWeight = FontWeight.Medium)
                setting.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                EchoField(value, onValueChange = { if (it.length <= 4096) { value = it; store.putString(setting.key, it); onChanged(setting.key) } },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
        }
        is SettingSlider -> {
            var value by remember { mutableStateOf((store.getInt(setting.key) ?: setting.defaultValue ?: setting.from).coerceIn(setting.from, setting.to)) }
            Labeled(setting.title, (setting.summary?.let { "$it · " } ?: "") + value) {
                val range = setting.from.toFloat()..setting.to.toFloat()
                val save = { store.putInt(setting.key, value); onChanged(setting.key) }
                RangeSlider(value.toFloat(), onValueChange = { value = it.roundToInt() }, range, step = 1f, onValueChangeFinished = save,
                    modifier = Modifier.padding(start = 16.dp).fillMaxWidth(0.5f), bigStep = maxOf(5f, (setting.to - setting.from) / 10f))
            }
        }
        is SettingList -> {
            var value by remember { mutableStateOf(store.getString(setting.key) ?: setting.defaultEntryIndex?.let { setting.entryValues.getOrNull(it) }) }
            Column {
                Text(setting.title, fontWeight = FontWeight.Medium)
                setting.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                val choose = { v: String -> value = v; store.putString(setting.key, v); onChanged(setting.key) }
                val entries = setting.entryValues.zip(setting.entryTitles)
                // Countries or languages: too many for buttons.
                if (entries.size > MANY_CHOICES) MenuPicker(entries, value, choose)
                else FlowRow(horizontalArrangement = Arrangement.spacedBy(ChoiceGap), verticalArrangement = Arrangement.spacedBy(ChoiceGap)) {
                    entries.forEach { (v, title) -> ChoiceChip(selected = v == value, onClick = { choose(v) }, label = { Text(title) }) }
                }
            }
        }
        is SettingMultipleChoice -> {
            var values by remember {
                mutableStateOf(store.getStringSet(setting.key) ?: setting.defaultEntryIndices.orEmpty().mapNotNull { setting.entryValues.getOrNull(it) }.toSet())
            }
            Column {
                Text(setting.title, fontWeight = FontWeight.Medium)
                setting.entryTitles.zip(setting.entryValues).forEach { (title, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(v in values, onCheckedChange = {
                            values = if (it) values + v else values - v
                            store.putStringSet(setting.key, values)
                            onChanged(setting.key)
                        })
                        Text(title)
                    }
                }
            }
        }
        is SettingOnClick -> Labeled(setting.title, setting.summary) {
            SecondaryButton(onClick = { scope.launch { runCatching { setting.onClick() }.onFailure(onError) } }) { Text(tr("Run")) }
        }
    }
}

/**
 * Title (and summary) with its control. Side by side when there is room, stacked on narrow
 * windows so that the text never gets squeezed into a single column of letters.
 */
@Composable
fun Labeled(title: String, summary: String?, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(segment(Modifier.fillMaxWidth())) {
        val text = @Composable { modifier: Modifier ->
            Column(modifier) {
                Text(title, fontWeight = FontWeight.Medium)
                summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        val available = maxWidth
        if (available < 620.dp) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                text(Modifier.fillMaxWidth())
                content()
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                text(Modifier.weight(1f).padding(end = 16.dp))
                androidx.compose.foundation.layout.Box(Modifier.widthIn(max = available * 0.62f)) { content() }
            }
        }
    }
}

/** True inside a group of settings, where each row has its own background. */
val LocalSegments = androidx.compose.runtime.staticCompositionLocalOf { false }

/** [base], as one row of such a group. */
@Composable
fun segment(base: Modifier): Modifier =
    if (!LocalSegments.current) base
    else base.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 20.dp, vertical = 14.dp)

/** Content of a group that is neither a switch nor a labelled setting: one row of its own. */
@Composable
fun Loose(content: @Composable () -> Unit) {
    if (!LocalSegments.current) return content()
    androidx.compose.foundation.layout.Box(segment(Modifier.fillMaxWidth())) {
        androidx.compose.runtime.CompositionLocalProvider(LocalSegments provides false, content = content)
    }
}
