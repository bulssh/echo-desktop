package dev.echodesktop.app.builtin

import com.sun.nio.file.ExtendedWatchEventModifier
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.ClosedWatchServiceException
import java.nio.file.FileSystems
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchEvent
import java.nio.file.WatchKey
import java.nio.file.WatchService

/**
 * Notices audio files added, changed or removed below the music folders, so that the library is
 * scanned again only when needed. Windows reports a whole folder tree by itself: the thread sleeps
 * until then. Other systems cannot watch a tree this way; F5 scans there.
 */
class LibraryWatcher {
    private val log = LoggerFactory.getLogger(LibraryWatcher::class.java)
    private var service: WatchService? = null
    @Volatile private var changed = false

    /** Whether something changed since the last call. */
    @Synchronized
    fun takeChange(): Boolean = changed.also { changed = false }

    /** Watches [folders] instead of the previous ones. */
    @Synchronized
    fun watch(folders: List<File>) {
        runCatching { service?.close() }
        service = null
        val created = runCatching { FileSystems.getDefault().newWatchService() }.getOrNull() ?: return
        val roots = HashMap<WatchKey, Path>()
        folders.filter { it.isDirectory }.forEach { folder ->
            try {
                val path = folder.toPath()
                roots[path.register(created, KINDS, ExtendedWatchEventModifier.FILE_TREE)] = path
            } catch (e: UnsupportedOperationException) {
                log.debug("Folder trees cannot be watched on this system: {}", e.message)
            } catch (e: java.io.IOException) {
                log.warn("A music folder cannot be watched: {}", e.javaClass.simpleName)
            }
        }
        if (roots.isEmpty()) {
            created.close()
            return
        }
        service = created
        Thread({ listen(created, roots) }, "library-watcher").apply { isDaemon = true }.start()
    }

    private fun listen(service: WatchService, roots: Map<WatchKey, Path>) {
        try {
            while (true) {
                val key = service.take()
                val root = roots[key]
                if (key.pollEvents().any { concernsMusic(it, root) }) synchronized(this) { changed = true }
                key.reset()
            }
        } catch (_: ClosedWatchServiceException) {
            // Other folders are watched now.
        }
    }

    private fun concernsMusic(event: WatchEvent<*>, root: Path?): Boolean {
        // Too many changes at once: Windows only says that there were some.
        val relative = event.context() as? Path ?: return true
        val file = root?.resolve(relative)?.toFile() ?: return true
        if (file.extension.lowercase() in LocalLibrary.EXTENSIONS) return true
        // A folder moved in or out brings its files without naming them. Its own "modified" events repeat theirs.
        return event.kind() != StandardWatchEventKinds.ENTRY_MODIFY && (file.isDirectory || !file.exists())
    }

    private companion object {
        val KINDS = arrayOf<WatchEvent.Kind<*>>(
            StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_DELETE, StandardWatchEventKinds.ENTRY_MODIFY,
        )
    }
}
