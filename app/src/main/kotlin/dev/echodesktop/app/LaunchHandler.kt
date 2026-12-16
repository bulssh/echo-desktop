package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.Navigator
import dev.echodesktop.app.ui.Screen
import kotlinx.coroutines.launch
import java.awt.Frame
import javax.swing.JOptionPane

/** Executes [LaunchRequest]s in the running window. */
object LaunchHandler {
    suspend fun handle(request: LaunchRequest, container: AppContainer, navigator: Navigator, actions: AppActions, window: Frame) {
        bringToFront(window)
        when (request) {
            LaunchRequest.Focus -> Unit
            is LaunchRequest.OpenExtension -> {
                val ext = container.extensions.music.value.find { it.id == request.extensionId }
                if (ext == null) container.events.messages.emit(Message("Extension '${request.extensionId}' is not installed"))
                else { container.extensions.select(ext); navigator.root(Screen.Home) }
            }
            is LaunchRequest.OpenItem -> {
                val ext = container.extensions.music.value.find { it.id == request.extensionId }
                if (ext == null) container.events.messages.emit(Message("Extension '${request.extensionId}' is not installed"))
                else actions.open(ext.id, request.item)
            }
            is LaunchRequest.InstallExtension -> {
                val answer = JOptionPane.showConfirmDialog(
                    window,
                    "Install the extension \"${request.file.name}\"?\n\nExtensions run code on your computer: only install files you trust.",
                    "Install extension", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE,
                )
                if (answer == JOptionPane.OK_OPTION) container.scope.launch {
                    runCatching { container.fileExtensions.install(request.file) }
                        .onSuccess { container.events.messages.emit(Message("Installed ${it.manifest.name}")) }
                        .onFailure { container.events.errors.emit(it) }
                }
            }
            is LaunchRequest.PlayFiles -> {
                val offline = container.builtins.offline.value as? OfflineExtension ?: return
                val tracks: List<Track> = request.files.mapNotNull { offline.trackForFile(it) }
                if (tracks.isNotEmpty()) actions.playTracks(OfflineExtension.ID, tracks, 0, null)
            }
        }
    }

    private fun bringToFront(window: Frame) {
        if (window.extendedState and Frame.ICONIFIED != 0) window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
        window.isVisible = true
        window.toFront()
        window.requestFocus()
    }
}
