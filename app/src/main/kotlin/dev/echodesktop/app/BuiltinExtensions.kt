package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.echodesktop.app.builtin.BuiltinDownloader
import dev.echodesktop.app.builtin.LocalLibrary
import dev.echodesktop.app.builtin.UnifiedExtension
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.core.extensions.ExtensionEntry
import dev.echodesktop.core.extensions.ExtensionSource
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.playback.SourceFetcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Extensions shipped with the application. */
class BuiltinExtensions(container: AppContainer, cipher: SecretCipher) : ExtensionSource {
    val library = LocalLibrary(File(container.paths.database, "local-library.json"))

    private val offlinePlaylists = PlaylistStore(File(container.paths.database, "playlists/offline"))
    /** Encrypted like the queue: tracks of a service can carry access tokens. */
    private val unifiedPlaylists = PlaylistStore(File(container.paths.database, "playlists/unified"), cipher, key = UnifiedExtension::trackKey)
    val offline: Lazy<ExtensionClient> = lazy {
        OfflineExtension(library, container.paths.musicFolder, offlinePlaylists, unifiedPlaylists)
    }

    val downloader: Lazy<ExtensionClient> = lazy {
        BuiltinDownloader(SourceFetcher(container.http), java.io.File(container.paths.cache, "downloads")) { id, item ->
            container.loadTracks(id, item)
        }
    }

    val unified: Lazy<ExtensionClient> = lazy {
        UnifiedExtension(unifiedPlaylists, { (offline.value as OfflineExtension).current(it) }) { container.extensions.music.value }
    }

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
