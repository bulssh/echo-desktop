package dev.echodesktop.app.builtin

import android.database.ContentObserver
import android.provider.MediaStore
import dev.echodesktop.app.EchoApplication
import java.io.File

/** Notices audio files added, changed or removed, so that the library is scanned again only when needed: Android tells it for the whole phone. */
class LibraryWatcher {
    @Volatile private var changed = false
    private var watching = false

    /** Whether something changed since the last call. */
    @Synchronized
    fun takeChange(): Boolean = changed.also { changed = false }

    @Suppress("UNUSED_PARAMETER")
    @Synchronized
    fun watch(folders: List<File>) {
        if (watching) return
        watching = true
        EchoApplication.instance.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true,
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) { changed = true }
            },
        )
    }
}
