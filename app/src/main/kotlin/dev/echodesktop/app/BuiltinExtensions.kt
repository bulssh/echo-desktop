package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.echodesktop.app.builtin.BuiltinDownloader
import dev.echodesktop.app.builtin.LocalLibrary
import dev.echodesktop.app.builtin.UnifiedExtension
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.core.extensions.ExtensionEntry
import dev.echodesktop.core.extensions.ExtensionSource
import dev.echodesktop.playback.SourceFetcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Extensions shipped with the application. */
class BuiltinExtensions(container: AppContainer) : ExtensionSource {
    val library = LocalLibrary(File(container.paths.database, "local-library.json"))
    val offline: Lazy<ExtensionClient> = lazy { OfflineExtension(library, container.paths.musicFolder) }

    val downloader: Lazy<ExtensionClient> = lazy {
        BuiltinDownloader(SourceFetcher(container.http), java.io.File(container.paths.cache, "downloads")) { id, item ->
            container.loadTracks(id, item)
        }
    }

    val unified: Lazy<ExtensionClient> = lazy { UnifiedExtension { container.extensions.music.value } }

    private val state = MutableStateFlow<List<Result<ExtensionEntry>>?>(null)
    override val extensions: StateFlow<List<Result<ExtensionEntry>>?> = state

    override suspend fun refresh() {
        state.value = listOf(
            Result.success(UnifiedExtension.metadata to unified),
            Result.success(OfflineExtension.metadata to offline),
            Result.success(BuiltinDownloader.metadata to downloader),
        )
    }
}
