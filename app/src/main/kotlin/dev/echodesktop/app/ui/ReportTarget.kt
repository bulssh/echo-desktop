package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.ui.components.loginTarget
import dev.echodesktop.core.AppEvents.Subject
import dev.echodesktop.core.downloads.DownloadFailedException
import dev.echodesktop.core.downloads.NoDownloaderException
import dev.echodesktop.core.extensions.AppException
import dev.echodesktop.core.extensions.ExtensionNotFoundException
import dev.echodesktop.core.extensions.RequiredExtensionsMissingException
import dev.echodesktop.core.util.DiskFullException
import java.net.ConnectException
import java.net.UnknownHostException

/** Where a touch on a report leads. Null when no page is concerned: its details are shown instead. */
internal object ReportTarget {
    fun of(error: Throwable, about: Subject?): Screen? {
        val causes = generateSequence(error) { it.cause }.take(DEPTH).toList()
        loginTarget(error)?.let { return Screen.Login(it.type, it.id) }
        if (causes.any { it is DownloadFailedException || it is DiskFullException }) return Screen.Downloads
        // Without a connection, no page would load and no extension is at fault.
        if (causes.any { it is UnknownHostException || it is ConnectException }) return null
        about?.let { return of(it) }
        if (causes.any { it is NoDownloaderException || it is ExtensionNotFoundException || it is RequiredExtensionsMissingException }) return Screen.Extensions
        return causes.filterIsInstance<AppException>().firstOrNull()?.extension?.let { Screen.ExtensionDetails(it.type, it.id) }
    }

    fun of(about: Subject): Screen? = when (about) {
        Subject.Extensions -> Screen.Extensions
        is Subject.OneExtension -> Screen.ExtensionDetails(about.type, about.id)
        is Subject.Item -> when (val item = about.item) {
            // A track has no page of its own: its album has it in its list.
            is Track -> item.album?.takeIf { it.id.isNotBlank() }?.let { Screen.Media(about.extensionId, it) }
            else -> Screen.Media(about.extensionId, item)
        }
    }

    private const val DEPTH = 6
}
