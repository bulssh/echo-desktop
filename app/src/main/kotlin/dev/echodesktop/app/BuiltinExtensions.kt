package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.echodesktop.app.builtin.BuiltinDownloader
import dev.echodesktop.app.builtin.DeezerExtension
import dev.echodesktop.app.builtin.DeviceLibrary
import dev.echodesktop.app.builtin.LocalLibrary
import dev.echodesktop.app.builtin.UnifiedExtension
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.builtin.YoutubeExtension
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.extensions.ExtensionEntry
import dev.echodesktop.core.extensions.ExtensionSource
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.library.SavedItems
import dev.echodesktop.core.downloads.DownloadTask
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.playback.SourceFetcher
import dev.echodesktop.services.deezer.DeezerCatalog
import dev.echodesktop.services.lyrics.BetterLyrics
import dev.echodesktop.services.lyrics.GeniusLyrics
import dev.echodesktop.services.lyrics.LrclibLyrics
import dev.echodesktop.services.radio.RadioBrowser
import dev.echodesktop.youtube.NewPipeCatalog
import dev.echodesktop.youtube.YoutubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Extensions shipped with the application. */
class BuiltinExtensions(container: AppContainer, private val cipher: SecretCipher) : ExtensionSource {
    private val database = container.paths.database
    val library = LocalLibrary(File(container.paths.database, "local-library.json"))

    private val offlinePlaylists = PlaylistStore(File(container.paths.database, "playlists/offline"))
    /** Encrypted like the queue: tracks of a service can carry access tokens. */
    private val unifiedPlaylists = PlaylistStore(File(container.paths.database, "playlists/unified"), cipher, key = UnifiedExtension::trackKey)
    private val savedItems = SavedItems(File(container.paths.database, "playlists/saved-unified.json"), cipher, UnifiedExtension::itemKey)
    val offline: Lazy<ExtensionClient> = lazy {
        OfflineExtension(library, container.paths.musicFolder, offlinePlaylists, unifiedPlaylists, savedItems)
    }

    val downloader: Lazy<ExtensionClient> = lazy {
        BuiltinDownloader(SourceFetcher(container.http), java.io.File(container.paths.cache, "downloads")) { id, item ->
            container.loadTracks(id, item)
        }
    }

    val unified: Lazy<ExtensionClient> = lazy {
        fun finished() = container.downloads.tasks.value.filter { it.status == DownloadTask.Status.Completed }.map { it.context }
        UnifiedExtension(unifiedPlaylists, savedItems, ::finished, { (offline.value as OfflineExtension).current(it) }) { container.extensions.music.value }
    }

    private val radio: Lazy<ExtensionClient> = lazy { RadioBrowser(container.http, { tr(it) }) }

    private val youtubePlaylists = PlaylistStore(File(database, "playlists/youtube"))
    private val youtubeMusic by lazy {
        YoutubeMusic(NewPipeCatalog(container.http), { tr(it) }) {
            withContext(Dispatchers.IO) { youtubePlaylists.find(PlaylistStore.LIKED)?.tracks.orEmpty() }
        }
    }

    private fun saved(name: String) = SavedItems(File(database, "playlists/saved-$name.json"), cipher, DeviceLibrary::itemKey)

    private val youtube: Lazy<ExtensionClient> = lazy {
        YoutubeExtension(youtubeMusic, DeviceLibrary(youtubePlaylists, saved("youtube"), youtubeMusic))
    }

    private val deezer: Lazy<ExtensionClient> = lazy {
        val catalog = DeezerCatalog(container.http, { youtubeMusic.soundOf(it) }, { tr(it) })
        DeezerExtension(catalog, PlaylistStore(File(database, "playlists/deezer")), saved("deezer"))
    }

    private val betterLyrics: Lazy<ExtensionClient> = lazy { BetterLyrics(container.http) }
    private val lrclib: Lazy<ExtensionClient> = lazy { LrclibLyrics(container.http) }
    private val genius: Lazy<ExtensionClient> = lazy { GeniusLyrics(container.http, { tr(it) }) }

    private val state = MutableStateFlow<List<Result<ExtensionEntry>>?>(null)
    override val extensions: StateFlow<List<Result<ExtensionEntry>>?> = state

    override suspend fun refresh() {
        state.value = listOf(
            Result.success(UnifiedExtension.metadata to unified),
            Result.success(OfflineExtension.metadata to offline),
            Result.success(YoutubeExtension.metadata to youtube),
            Result.success(DeezerExtension.metadata to deezer),
            Result.success(RadioBrowser.metadata to radio),
            Result.success(BuiltinDownloader.metadata to downloader),
            Result.success(BetterLyrics.metadata to betterLyrics),
            Result.success(LrclibLyrics.metadata to lrclib),
            Result.success(GeniusLyrics.metadata to genius),
        )
    }
}
