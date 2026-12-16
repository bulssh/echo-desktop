package dev.echodesktop.app.ui.screens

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.state.ToggleableState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import java.awt.Desktop
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadsScreen(container: AppContainer) {
    val tasks by container.downloads.tasks.collectAsState()
    val sorted = remember(tasks) { tasks.sortedByDescending { it.createdAt } }
    // Selection by id; bulk actions apply to the selection, or to every task when nothing is selected.
    var selected by remember { mutableStateOf(setOf<String>()) }
    val existing = sorted.map { it.id }.toSet()
    val chosen = selected.intersect(existing)
    val target = chosen.ifEmpty { existing }
    val dm = container.downloads
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Downloads"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { runCatching { container.paths.downloads.mkdirs(); Desktop.getDesktop().open(container.paths.downloads) } }) { Text(tr("Open folder")) }
            OutlinedButton(onClick = { dm.clearFinished() }) { Text(tr("Clear finished")) }
        }
        Text(tr("Files are saved in {} and appear in the Offline extension.", container.paths.downloads),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (sorted.isEmpty()) {
            Text(tr("Nothing downloaded yet. Use \"Download\" in the menu of a track, album or playlist (right click)."))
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
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(sorted, key = { it.id }) { task ->
                DownloadRow(container, task, task.id in chosen) { on -> selected = if (on) selected + task.id else selected - task.id }
            }
        }
    }
}

@Composable
private fun DownloadRow(container: AppContainer, task: DownloadTask, checked: Boolean, onCheck: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (checked) colors.surfaceContainerHigh else colors.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Checkbox(checked, onCheckedChange = onCheck)
        Cover(task.context.track.cover, 44.dp, shape = RoundedCornerShape(4.dp))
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
                TextButton(onClick = { runCatching { Desktop.getDesktop().open(File(path).parentFile) } }) { Text(tr("Show")) }
            }
        }
        TextButton(onClick = { container.downloads.remove(task.id) }) { Text(tr("Remove")) }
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
    DownloadTask.Status.Failed -> tr("Failed: {}", task.error)
    DownloadTask.Status.Cancelled -> tr("Cancelled")
    DownloadTask.Status.Paused -> tr("Paused")
}

private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_048_576.0)
