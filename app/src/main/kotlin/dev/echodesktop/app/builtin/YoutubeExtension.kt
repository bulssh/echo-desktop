package dev.echodesktop.app.builtin

import dev.brahmkshatriya.echo.common.clients.AlbumClient
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.LibraryFeedClient
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.PlaylistEditCoverClient
import dev.brahmkshatriya.echo.common.clients.QuickSearchClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.SaveClient
import dev.brahmkshatriya.echo.common.clients.ShareClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.youtube.YoutubeMusic

/** YouTube Music, built in and without an account: the music comes from [music], the rest is kept in [library]. */
class YoutubeExtension(private val music: YoutubeMusic, private val library: DeviceLibrary) :
    ExtensionClient, HomeFeedClient by music, QuickSearchClient by music, TrackClient by music, AlbumClient by music, ArtistClient by music,
    RadioClient by music, ShareClient by music, LibraryFeedClient by library, PlaylistEditCoverClient by library, LikeClient by library,
    SaveClient by library {

    override suspend fun getSettingItems(): List<Setting> = emptyList()
    override fun setSettings(settings: Settings) = Unit // Nothing to set.

    companion object {
        /** The id of the extension that reads the same service: what Echo keeps about it carries over. */
        const val ID = "Youtube_music"

        val metadata = Metadata(
            className = YoutubeExtension::class.java.name, path = "", importType = ImportType.BuiltIn, type = ExtensionType.MUSIC,
            id = ID, name = "YouTube Music", version = "1.0.0", description = "Music and videos of YouTube, without an account", author = "Echo Desktop",
        )
    }
}
