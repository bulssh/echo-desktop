package dev.echodesktop.app.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import dev.brahmkshatriya.echo.common.models.Message
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.logging.LogFile
import org.slf4j.LoggerFactory
import java.io.File

// Android version of the functions that the shared code calls: same names as in app/src/main/kotlin/dev/echodesktop/app/platform.

/** The system's own windows to choose files, opened for the activity on screen. */
object FileChooser {
    private var open: ActivityResultLauncher<Array<String>>? = null
    private var create: ActivityResultLauncher<String>? = null
    private var onOpened: ((Uri) -> Unit)? = null
    private var onCreated: ((Uri) -> Unit)? = null

    /** To call when the activity is created. */
    fun attach(activity: ComponentActivity) {
        open = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> onOpened?.also { onOpened = null }?.let { uri?.let(it) } }
        create = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            onCreated?.also { onCreated = null }?.let { uri?.let(it) }
        }
    }

    fun open(use: (Uri) -> Unit) { onOpened = use; open?.launch(arrayOf("*/*")) }
    fun create(name: String, use: (Uri) -> Unit) { onCreated = use; create?.launch(name) }

    /** A copy of [uri] under its own name, that the rest of Echo reads as any file. */
    fun copy(uri: Uri): File {
        val app = EchoApplication.instance
        val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: uri.lastPathSegment ?: "file"
        val folder = File(app.cacheDir, "picked/${System.nanoTime()}").apply { parentFile?.deleteRecursively(); mkdirs() }
        val copy = File(folder, name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(MAX_NAME))
        app.contentResolver.openInputStream(uri).use { from -> copy.outputStream().use { checkNotNull(from) { "the file cannot be read" }.copyTo(it) } }
        return copy
    }

    private const val MAX_NAME = 120
}

private val log = LoggerFactory.getLogger("dev.echodesktop.app.platform.Files")

private fun reported(block: () -> Unit) = Thread({
    runCatching(block).onFailure {
        log.warn("A file could not be used", it)
        EchoApplication.instance.session.value?.container?.events?.errors?.tryEmit(it)
    }
}, "files").start()

@Suppress("UNUSED_PARAMETER")
fun pickFile(title: String, extensions: Set<String> = emptySet(), use: (File) -> Unit) = FileChooser.open { uri ->
    reported {
        val file = FileChooser.copy(uri)
        require(extensions.isEmpty() || file.extension.lowercase() in extensions) { tr("Choose a file of type {}", extensions.joinToString(", ") { ".$it" }) }
        use(file)
    }
}

/** Nothing here calls it: the music of a phone is found by Android, without a folder to choose. */
@Suppress("UNUSED_PARAMETER")
fun pickFolder(title: String, use: (File) -> Unit) = Unit

@Suppress("UNUSED_PARAMETER")
fun saveFile(title: String, name: String, write: (File) -> Unit) = FileChooser.create(name) { uri ->
    reported {
        val app = EchoApplication.instance
        val file = File(app.cacheDir, "saved").apply { mkdirs() }.resolve(name)
        write(file)
        app.contentResolver.openOutputStream(uri, "wt").use { to -> file.inputStream().use { it.copyTo(checkNotNull(to) { "the file cannot be written" }) } }
        file.delete()
    }
}

/**
 * No application may open the folder of another one: the log goes out as files to share, and the folder of the downloads
 * opens in the files of the phone.
 */
fun openFolder(folder: File) {
    val app = EchoApplication.instance
    runCatching {
        if (folder.startsWith(app.filesDir)) {
            val uris = LogFile.files().map { FileProvider.getUriForFile(app, "${app.packageName}.files", it) }
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/plain").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            app.startActivity(Intent.createChooser(send, tr("Share")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            val path = folder.path.substringAfter("/storage/emulated/0/")
            val uri = "content://com.android.externalstorage.documents/document/primary%3A${Uri.encode(path)}".toUri()
            app.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.document/directory").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.onFailure {
        log.warn("A folder cannot be opened", it)
        EchoApplication.instance.session.value?.container?.events?.messages?.tryEmit(Message(folder.path))
    }
}

fun copyText(text: String) =
    EchoApplication.instance.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Echo", text))

val systemName: String get() = "Android ${Build.VERSION.RELEASE} · ${Build.SUPPORTED_ABIS.firstOrNull()}"

val hasDiagnostics: Boolean get() = false
