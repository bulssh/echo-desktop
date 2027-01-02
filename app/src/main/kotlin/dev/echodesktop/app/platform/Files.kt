package dev.echodesktop.app.platform

import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.platformwindows.WindowsFolderDialog
import dev.echodesktop.platformwindows.WindowsPlatform
import java.awt.Desktop
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import javax.swing.JFileChooser
import kotlin.concurrent.thread
import org.slf4j.LoggerFactory

// Everything in this package is specific to the desktop: the Android application has its own version of each
// function, with the same name (android/src/main/kotlin/dev/echodesktop/app/platform).

/** Asks for a file whose name ends with one of [extensions] (all files when empty); [use] is not called when nothing is chosen. */
fun pickFile(title: String, extensions: Set<String> = emptySet(), use: (File) -> Unit) {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
        if (extensions.isNotEmpty()) {
            setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in extensions }
            // Windows ignores the filter above, but takes patterns in place of a name.
            if (WindowsPlatform.isWindows) file = extensions.joinToString(";") { "*.$it" }
        }
        // Without a folder, Windows opens the one Echo was started from: its own system folder after an installation.
        directory = startFolder(extensions)?.path
        isVisible = true
    }
    dialog.files?.firstOrNull()?.let(use)
}

/** Where files of these kinds usually are. */
private fun startFolder(extensions: Set<String>): File? = runCatching {
    val home = File(System.getProperty("user.home"))
    if (!WindowsPlatform.isWindows) return@runCatching home
    if ("png" in extensions) WindowsPlatform.pictures() else home.resolve("Downloads")
}.getOrNull()?.takeIf { it.isDirectory }

/** Asks where to save a file named [name]; [write] is not called when nothing is chosen. */
fun saveFile(title: String, name: String, write: (File) -> Unit) {
    val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE).apply {
        file = name
        directory = startFolder(emptySet())?.path
        isVisible = true
    }
    dialog.files?.firstOrNull()?.let(write)
}

/** Asks for a folder; [use] is not called when nothing is chosen. */
fun pickFolder(title: String, use: (File) -> Unit) {
    if (!WindowsPlatform.isWindows) {
        // For trials on another system: the applications are installed on Windows only.
        val chooser = JFileChooser().apply { dialogTitle = title; fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) use(chooser.selectedFile)
        return
    }
    val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
    thread(name = "folder-dialog", isDaemon = true) {
        runCatching { WindowsFolderDialog.pick(title, owner) }
            .onSuccess { folder -> if (folder != null) EventQueue.invokeLater { use(folder) } }
            .onFailure { LoggerFactory.getLogger("dev.echodesktop.app.platform.Files").warn("No folder dialog", it) }
    }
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
