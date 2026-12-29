package dev.echodesktop.app.ui.screens

import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.ui.listRoom
import dev.echodesktop.app.platform.openFolder
import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.app.ui.PageMargin
import dev.echodesktop.app.ui.pane
import dev.echodesktop.app.ui.selected
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.components.SecondaryButton
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.rotate
import dev.echodesktop.app.ui.components.LineIcons
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.state.ToggleableState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.core.downloads.DownloadTask
import java.io.File

/** Sections of the downloads screen, in display order; [open] = expanded the first time. */
private enum class DownloadSection(val label: String, val open: Boolean, val statuses: Set<DownloadTask.Status>) {
    Active("In progress", true, setOf(DownloadTask.Status.Running, DownloadTask.Status.Queued)),
    Paused("Paused", true, setOf(DownloadTask.Status.Paused)),
    Failed("Failed", true, setOf(DownloadTask.Status.Failed)),
    Cancelled("Cancelled", false, setOf(DownloadTask.Status.Cancelled)),
    Completed("Done", false, setOf(DownloadTask.Status.Completed)),
}

/** Expanded / collapsed sections, kept while the app runs (the screen is left and reopened often). */
private val expandedSections = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()

/** Collapsible section title: arrow, name, count and optional actions on the right. */
@Composable
internal fun SectionHeader(key: String, label: String, count: Int, defaultOpen: Boolean, actions: @Composable () -> Unit = {}) {
    val open = expandedSections[key] ?: defaultOpen
    val angle by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f)
    Row(
        Modifier.fillMaxWidth().clip(Corners.Item).clickable(onClickLabel = label) { expandedSections[key] = !open }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(LineIcons.Right, null, Modifier.size(16.dp).rotate(if (I18n.isRightToLeft) -angle else angle), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(count.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f))
        actions()
    }
}

internal fun isSectionOpen(key: String, defaultOpen: Boolean) = expandedSections[key] ?: defaultOpen

/** Download manager: every task grouped by status, each group collapsible. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadsScreen(container: AppContainer, onShowOffline: () -> Unit = {}) {
    val tasks by container.downloads.tasks.collectAsState()
    val sorted = remember(tasks) { tasks.sortedByDescending { it.createdAt } }
    val groups = remember(sorted) { DownloadSection.entries.associateWith { sec -> sorted.filter { it.status in sec.statuses } } }
    // Selection by id; bulk actions apply to the selection, or to every task when nothing is selected.
    var selected by remember { mutableStateOf(setOf<String>()) }
    val existing = sorted.map { it.id }.toSet()
    val chosen = selected.intersect(existing)
    val target = chosen.ifEmpty { existing }
    val dm = container.downloads
    Column(Modifier.fillMaxSize().padding(horizontal = PageMargin, vertical = if (Look.material3) 12.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        dev.echodesktop.app.ui.components.AdaptiveHeader(lead = { narrow -> if (!Look.material3) PageTitle(tr("Downloads"), narrow) }) {
            SecondaryButton(onClick = onShowOffline) { Text(tr("Available offline"), maxLines = 1) }
            SecondaryButton(onClick = { openFolder(container.paths.downloads) }) { Text(tr("Open folder"), maxLines = 1) }
            SecondaryButton(onClick = { dm.clearFinished() }) { Text(tr("Clear finished"), maxLines = 1) }
        }
        if (sorted.isEmpty()) {
            Text(nothingDownloaded())
            return@Column
        }
        // Bulk bar: select all, then pause / resume / retry / cancel / remove.
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val state = when {
                chosen.isEmpty() -> ToggleableState.Off
                chosen.size == existing.size -> ToggleableState.On
                else -> ToggleableState.Indeterminate
            }
            TriStateCheckbox(state, onClick = { selected = if (state == ToggleableState.On) emptySet() else existing })
            Text(
                if (chosen.isEmpty()) tr("All ({})", existing.size.toString()) else tr("{} selected", chosen.size.toString()),
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 8.dp),
            )
            TextButton(onClick = { dm.pauseAll(target) }) { Text(tr("Pause all")) }
            TextButton(onClick = { dm.retryAll(target) }) { Text(tr("Resume / retry all")) }
            TextButton(onClick = { dm.cancelAll(target) }) { Text(tr("Cancel all")) }
            TextButton(onClick = { dm.removeAll(target); selected = emptySet() }) { Text(tr("Remove from list")) }
        }
        LazyColumn(contentPadding = listRoom(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DownloadSection.entries.forEach { sec ->
                val list = groups[sec].orEmpty()
                if (list.isEmpty()) return@forEach
                val key = "dl-" + sec.name
                item(key = key) {
                    SectionHeader(key, tr(sec.label), list.size, sec.open) {
                        val ids = list.map { it.id }.toSet()
                        when (sec) {
                            DownloadSection.Active -> TextButton(onClick = { dm.pauseAll(ids) }) { Text(tr("Pause all")) }
                            DownloadSection.Paused, DownloadSection.Failed, DownloadSection.Cancelled ->
                                TextButton(onClick = { dm.retryAll(ids) }) { Text(tr("Resume / retry all")) }
                            DownloadSection.Completed -> TextButton(onClick = onShowOffline) { Text(tr("Available offline")) }
                        }
                        TextButton(onClick = { dm.removeAll(ids); selected = selected - ids }) { Text(tr("Remove from list")) }
                    }
                }
                if (isSectionOpen(key, sec.open)) {
                    items(list, key = { it.id }) { task ->
                        DownloadRow(container, task, task.id in chosen) { on -> selected = if (on) selected + task.id else selected - task.id }
                    }
                }
            }
        }
    }
}

/**
 * Music available on this computer: finished downloads whose file still exists, grouped by the
 * album or playlist they were downloaded from. A click plays from the disk, also offline.
 */
@Composable
fun OfflineScreen(container: AppContainer, actions: dev.echodesktop.app.ui.AppActions, onShowDownloads: () -> Unit) {
    val tasks by container.downloads.tasks.collectAsState()
    val active = tasks.count { it.status == DownloadTask.Status.Running || it.status == DownloadTask.Status.Queued }
    // File checks run off the UI thread; the list refreshes when the downloads change.
    var done by remember { mutableStateOf<List<DownloadTask>?>(null) }
    // Disk space taken by those files, read in the same pass (one stat per file).
    var totalBytes by remember { mutableStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(tasks) {
        val (files, bytes) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { localFiles(tasks) }
        totalBytes = bytes
        done = files
    }
    val singles = tr("Single tracks")
    val groups = remember(done) { done.orEmpty().groupBy { it.context.context?.title ?: singles } }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun play(list: List<DownloadTask>, start: Int, shuffle: Boolean = false) = scope.launch {
        val offline = container.builtins.offline.value as? dev.echodesktop.app.builtin.OfflineExtension ?: return@launch
        // Keep the clicked track as the starting one even if some files can no longer be read.
        val pairs = list.mapIndexedNotNull { i, t -> t.file?.let { offline.trackForFile(File(it)) }?.let { i to it } }
        if (pairs.isEmpty()) return@launch
        val index = pairs.indexOfFirst { it.first == start }.coerceAtLeast(0)
        actions.playTracks(dev.echodesktop.app.builtin.OfflineExtension.ID, pairs.map { it.second }, index, null, shuffle)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = PageMargin, vertical = if (Look.material3) 12.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        dev.echodesktop.app.ui.components.AdaptiveHeader(lead = { narrow -> if (!Look.material3) PageTitle(tr("Available offline"), narrow) }) {
            SecondaryButton(onClick = onShowDownloads) {
                Text(if (active > 0) tr("Downloads in progress ({})", active.toString()) else tr("Downloads"), maxLines = 1)
            }
            SecondaryButton(onClick = { openFolder(container.paths.downloads) }) { Text(tr("Open folder"), maxLines = 1) }
        }
        Text(tr("Files are saved in {} and appear in the Offline extension.", container.paths.downloads),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val list = done ?: return@Column
        if (list.isNotEmpty()) {
            Text(tr("{} tracks · {} on disk", list.size.toString(), diskSize(totalBytes)),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        if (list.isEmpty()) {
            Text(nothingDownloaded())
            return@Column
        }
        LazyColumn(contentPadding = listRoom(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { (title, group) ->
                val key = "off-$title"
                item(key = key) {
                    SectionHeader(key, title, group.size, true) {
                        TextButton(onClick = { play(group, 0) }) { Text(tr("Play")) }
                        TextButton(onClick = { play(group, 0, shuffle = true) }) { Text(tr("Shuffle")) }
                    }
                }
                if (isSectionOpen(key, true)) {
                    items(group.size, key = { "$key/${group[it].id}" }) { i ->
                        val task = group[i]
                        Row(
                            Modifier.fillMaxWidth().clip(Corners.Item).clickable { play(group, i) }
                                .padding(start = 30.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Cover(task.context.track.shownCover(), 36.dp, shape = Corners.Item)
                            Column(Modifier.weight(1f)) {
                                Text(task.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                Text(task.context.track.artists.joinToString(", ") { it.name }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { File(task.file!!).parentFile?.let(::openFolder) }) { Text(tr("Show")) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadRow(container: AppContainer, task: DownloadTask, checked: Boolean, onCheck: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(Corners.Item).background(if (checked) colors.selected else colors.pane)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Checkbox(checked, onCheckedChange = onCheck)
        Cover(task.context.track.shownCover(), 44.dp, shape = Corners.Item)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(task.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(statusText(task), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (task.status == DownloadTask.Status.Failed) colors.error else colors.onSurfaceVariant)
            if (task.status == DownloadTask.Status.Running) {
                val p = task.progress
                if (p.size > 0) LinearProgressIndicator(progress = { (p.progress.toFloat() / p.size).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        when (task.status) {
            DownloadTask.Status.Queued, DownloadTask.Status.Running -> {
                TextButton(onClick = { container.downloads.pause(task.id) }) { Text(tr("Pause")) }
                TextButton(onClick = { container.downloads.cancel(task.id) }) { Text(tr("Cancel")) }
            }
            DownloadTask.Status.Paused -> TextButton(onClick = { container.downloads.retry(task.id) }) { Text(tr("Resume")) }
            DownloadTask.Status.Failed, DownloadTask.Status.Cancelled ->
                TextButton(onClick = { container.downloads.retry(task.id) }) { Text(tr("Retry")) }
            DownloadTask.Status.Completed -> task.file?.let { path ->
                TextButton(onClick = { File(path).parentFile?.let(::openFolder) }) { Text(tr("Show")) }
            }
        }
        TextButton(onClick = { container.downloads.remove(task.id) }) { Text(tr("Remove from list")) }
    }
}

private fun statusText(task: DownloadTask): String = when (task.status) {
    DownloadTask.Status.Queued -> tr("Waiting")
    DownloadTask.Status.Running -> when (task.step) {
        DownloadTask.Step.Downloading -> {
            val p = task.progress
            tr("Downloading") + " " + mb(p.progress) + (if (p.size > 0) " / " + mb(p.size) else "") + (if (p.speed > 0) " · ${mb(p.speed)}/s" else "")
        }
        else -> tr(task.step.name)
    }
    DownloadTask.Status.Completed -> tr("Done") + " · ${task.file}"
    DownloadTask.Status.Failed -> tr("Failed: {}", task.error?.let(dev.echodesktop.app.i18n.I18n::message))
    DownloadTask.Status.Cancelled -> tr("Cancelled")
    DownloadTask.Status.Paused -> tr("Paused")
}

/**
 * Finished downloads whose file still exists, newest first, and the total size of those files.
 * A file counted twice (two tasks for the same path) is only added once.
 */
internal fun localFiles(tasks: List<DownloadTask>): Pair<List<DownloadTask>, Long> {
    val seen = HashSet<String>()
    var bytes = 0L
    val files = tasks.filter { task ->
        if (task.status != DownloadTask.Status.Completed) return@filter false
        val f = task.file?.let(::File) ?: return@filter false
        val size = runCatching { if (f.isFile) f.length() else -1L }.getOrDefault(-1L)
        if (size < 0) return@filter false
        if (seen.add(f.absolutePath)) bytes += size
        true
    }.sortedByDescending { it.createdAt }
    return files to bytes
}

/** Size in the app's language (Mo / MB). */
private fun diskSize(bytes: Long) = dev.echodesktop.core.monitor.formatBytes(bytes, dev.echodesktop.app.i18n.I18n.locale)

private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_048_576.0)

/** Page title, one size smaller in narrow windows so a long word is not broken in two. */
@Composable
private fun PageTitle(text: String, narrow: Boolean) {
    Text(text, style = if (narrow) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium)
}

/** A phone has no right click: that part of the text is left out there. */
private fun nothingDownloaded(): String {
    val text = tr("Nothing downloaded yet. Use \"Download\" in the menu of a track, album or playlist (right-click).")
    return if (IS_DESKTOP) text else text.replace(Regex("""\s*[(（][^)）]*[)）]"""), "")
}
