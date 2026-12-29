package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.ui.AppActions
import dev.echodesktop.app.ui.Navigator
import dev.echodesktop.app.ui.Screen
import kotlinx.coroutines.launch

/** Executes [LaunchRequest]s; the activity is already on screen. */
object LaunchHandler {
    suspend fun handle(request: LaunchRequest, container: AppContainer, navigator: Navigator, actions: AppActions) {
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
            is LaunchRequest.InstallExtension -> container.scope.launch { actions.installExtension(request.file) }
            is LaunchRequest.PlayFiles -> {
                val offline = container.builtins.offline.value as? OfflineExtension ?: return
                val tracks: List<Track> = request.files.mapNotNull { offline.trackForFile(it) }
                if (tracks.isNotEmpty()) actions.playTracks(OfflineExtension.ID, tracks, 0, null)
            }
        }
    }
}
