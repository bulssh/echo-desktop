package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toResourceUriImageHolder
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Source.Companion.toSource
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.extensions.ExtensionEntry
import dev.echodesktop.core.extensions.ExtensionSource
import kotlinx.coroutines.flow.flowOf
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Radio stations that do not exist: countries, then stations, no likes and no library, like the real radio extensions. */
internal object SampleRadio : ExtensionClient, HomeFeedClient, SearchFeedClient, TrackClient {
    const val ID = "sample-radio"

    /** Address of the sound that every station plays; without one, nothing can be heard. */
    @Volatile var sound: String? = null
    private val names = listOf("Harbour FM", "Radio Lantern", "Blue Tram", "Hazel Jazz", "Night Ferry", "Orchard 98", "Chalk Radio", "Paper Moon", "Shallow Water", "Radio Quartz", "Tin Roof", "Halo Classics")
    val stations = names.mapIndexed { i, name -> Track("station$i", name, cover = logo(i, name), streamables = listOf(Streamable.server("https://example.invalid/$i", 0))) }

    /** A logo with the name written up to its edges, like many real ones; every fourth one is wider than tall. */
    private fun logo(i: Int, name: String): ImageHolder {
        val (w, h) = if (i % 4 == 3) 300 to 160 else 240 to 240
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color.getHSBColor(i / 12f, 0.55f, 0.85f)
        g.fillRect(0, 0, w, h)
        g.color = Color.BLACK
        g.fillOval(w / 2 - 45, h / 2 - 60, 90, 90)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 30)
        g.drawString(name.uppercase(), (w - g.fontMetrics.stringWidth(name.uppercase())) / 2, h - 20)
        g.dispose()
        val file = File.createTempFile("logo", ".png").apply { deleteOnExit() }
        ImageIO.write(image, "png", file)
        return file.toURI().toString().toResourceUriImageHolder()
    }

    private val metadata = Metadata("x", "", ImportType.BuiltIn, ExtensionType.MUSIC, ID, "Sample Radio", "1", "", "test")
    val source = object : ExtensionSource {
        override val extensions = flowOf(listOf(Result.success<ExtensionEntry>(metadata to lazy<ExtensionClient> { SampleRadio })))
        override suspend fun refresh() {}
    }

    fun all(): Feed<Shelf> = stations.map { it.toShelf() }.toFeed()

    fun home(): Feed<Shelf> {
        val countries = listOf("Bhutan", "Canada", "Chad", "Denmark", "France", "Ghana", "Hungary", "Italy", "Japan", "Kenya", "Morocco", "Norway", "Peru", "Portugal", "Spain", "Thailand", "Uruguay")
        return listOf<Shelf>(Shelf.Lists.Categories("countries", "Countries", countries.map { Shelf.Category(it, it, all()) }, type = Shelf.Lists.Type.Grid)).toFeed()
    }

    override suspend fun loadHomeFeed() = home()
    override suspend fun loadSearchFeed(query: String): Feed<Shelf> = stations.filter { it.title.contains(query, ignoreCase = true) }.map { it.toShelf() }.toFeed()
    override suspend fun loadTrack(track: Track, isDownload: Boolean) = track
    override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media = Streamable.Media.Server(listOf((sound ?: streamable.id).toSource(isLive = true)), false)
    override suspend fun loadFeed(track: Track): Feed<Shelf>? = null
    override suspend fun getSettingItems(): List<Setting> = emptyList()
    override fun setSettings(settings: Settings) {}
}
