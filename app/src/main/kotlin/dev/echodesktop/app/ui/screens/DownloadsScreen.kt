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
import androidx.compose.material3.Card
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

@Composable
fun DownloadsScreen(container: AppContainer) {
    val tasks by container.downloads.tasks.collectAsState()
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Downloads"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { runCatching { container.paths.downloads.mkdirs(); Desktop.getDesktop().open(container.paths.downloads) } }) { Text(tr("Open folder")) }
            OutlinedButton(onClick = { container.downloads.clearFinished() }) { Text(tr("Clear finished")) }
        }
        Text(tr("Files are saved in {} and appear in the Offline extension.", container.paths.downloads),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (tasks.isEmpty()) Text(tr("Nothing downloaded yet. Use \"Download\" in the menu of a track, album or playlist (right click)."))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tasks.sortedByDescending { it.createdAt }, key = { it.id }) { task -> DownloadRow(container, task) }
        }
    }
}

@Composable
private fun DownloadRow(container: AppContainer, task: DownloadTask) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Cover(task.context.track.cover, 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(task.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(statusText(task), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (task.status == DownloadTask.Status.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (task.status == DownloadTask.Status.Running) {
                    val p = task.progress
                    if (p.size > 0) LinearProgressIndicator(progress = { (p.progress.toFloat() / p.size).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            when (task.status) {
                DownloadTask.Status.Queued, DownloadTask.Status.Running ->
                    TextButton(onClick = { container.downloads.cancel(task.id) }) { Text(tr("Cancel")) }
                DownloadTask.Status.Failed, DownloadTask.Status.Cancelled ->
                    TextButton(onClick = { container.downloads.retry(task.id) }) { Text(tr("Retry")) }
                DownloadTask.Status.Completed -> task.file?.let { path ->
                    TextButton(onClick = { runCatching { Desktop.getDesktop().open(File(path).parentFile) } }) { Text(tr("Show")) }
                }
            }
            TextButton(onClick = { container.downloads.remove(task.id) }) { Text(tr("Remove")) }
        }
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
}

private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_048_576.0)
