package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SaveClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.SettingTextInput
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.core.library.PlaylistStore
import dev.echodesktop.core.library.SavedItems
import dev.echodesktop.services.deezer.DeezerCatalog
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

/** Deezer, built in and without an account: its public [catalog], and the public part of a profile given in the settings. */
class DeezerExtension private constructor(
    private val catalog: DeezerCatalog,
    private val library: DeviceLibrary,
    private val profile: Profile,
) : ExtensionClient, HomeFeedClient by catalog, SearchFeedClient by catalog, TrackClient by catalog, AlbumClient by catalog, ArtistClient by catalog,
    RadioClient by catalog, ShareClient by catalog, LibraryFeedClient by library, PlaylistEditCoverClient by library, LikeClient by library,
    SaveClient by library {

    private class Profile { @Volatile var settings: Settings? = null }

    override fun setSettings(settings: Settings) {
        profile.settings = settings
    }

    override suspend fun getSettingItems(): List<Setting> = listOf(
        SettingTextInput(
            tr("Deezer profile"), KEY_PROFILE,
            tr("Address of your profile page on deezer.com: its public playlists, albums and artists are shown in the library."),
        ),
    )

    companion object {
        const val ID = "deezer"
        private const val KEY_PROFILE = "public_profile"
        private val log = LoggerFactory.getLogger(DeezerExtension::class.java)

        operator fun invoke(catalog: DeezerCatalog, store: PlaylistStore, saved: SavedItems): DeezerExtension {
            val profile = Profile()
            return DeezerExtension(catalog, DeviceLibrary(store, saved, catalog) { shown(catalog, profile) }, profile)
        }

        /** Without an answer of Deezer, what is kept on this computer must stay within reach. */
        private suspend fun shown(catalog: DeezerCatalog, profile: Profile): List<Shelf> = try {
            profile.settings?.getString(KEY_PROFILE)?.let(DeezerCatalog::profileId)?.let { catalog.library(it) }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("The Deezer profile cannot be read: {}", e.toString())
            emptyList()
        }

        val metadata = Metadata(
            className = DeezerExtension::class.java.name, path = "", importType = ImportType.BuiltIn, type = ExtensionType.MUSIC,
            id = ID, name = "Deezer", version = "1.0.0", description = "Catalogue of Deezer, with the sound of YouTube Music", author = "Echo Desktop",
        )
    }
}
