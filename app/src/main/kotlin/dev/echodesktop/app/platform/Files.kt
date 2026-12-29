package dev.echodesktop.app.platform

import dev.echodesktop.core.telemetry.Telemetry
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File

// Everything in this package is specific to the desktop: the Android application has its own version of each
// function, with the same name (android/src/main/kotlin/dev/echodesktop/app/platform).

/** Asks for a file whose name ends with one of [extensions] (all files when empty); [use] is not called when nothing is chosen. */
fun pickFile(title: String, extensions: Set<String> = emptySet(), use: (File) -> Unit) {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
        if (extensions.isNotEmpty()) setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in extensions }
        isVisible = true
    }
    dialog.files?.firstOrNull()?.let(use)
}

/** Asks where to save a file named [name]; [write] is not called when nothing is chosen. */
fun saveFile(title: String, name: String, write: (File) -> Unit) {
    val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE).apply { file = name; isVisible = true }
    dialog.files?.firstOrNull()?.let(write)
}

/** Shows a folder in the file explorer. */
fun openFolder(folder: File) {
    runCatching { folder.mkdirs(); Desktop.getDesktop().open(folder) }
}

fun copyText(text: String) = Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)

/** The system, for the "About" section and the logs. */
val systemName: String get() = "${System.getProperty("os.name")} ${System.getProperty("os.arch")} · Java ${System.getProperty("java.version")}"

/** The debug recorder can be opened from the settings. */
val hasDiagnostics: Boolean get() = Telemetry.backend != null
