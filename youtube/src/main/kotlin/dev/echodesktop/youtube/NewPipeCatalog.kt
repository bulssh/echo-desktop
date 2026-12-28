package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.util.Locale

/** YouTube and YouTube Music, read by NewPipeExtractor without an account. */
class NewPipeCatalog(http: OkHttpClient, locale: Locale = Locale.getDefault()) : YoutubeCatalog {
    private val youtube by lazy {
        // Trending music depends on the country; without one in the system settings, the extractor's own is used.
        val country = locale.country.takeIf { it.length == 2 }?.let(::ContentCountry) ?: ContentCountry.DEFAULT
        NewPipe.init(ExtractorHttp(http), Localization("en", "GB"), country)
        ServiceList.YouTube
    }

    override fun search(query: String, kind: SearchKind): CatalogPage<EchoMediaItem> {
        val filter = when (kind) {
            SearchKind.Songs -> YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
            SearchKind.Albums -> YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS
            SearchKind.Artists -> YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS
            SearchKind.Playlists -> YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS
            SearchKind.Videos -> YoutubeSearchQueryHandlerFactory.VIDEOS
        }
        val extractor = youtube.getSearchExtractor(query, listOf(filter), "")
        extractor.fetchPage()
        return pages(extractor) { item(it, isAlbum = kind == SearchKind.Albums) }
    }

    override fun suggestions(query: String): List<String> = youtube.suggestionExtractor.suggestionList(query)

    override fun trending(): CatalogPage<Track> {
        val extractor = youtube.kioskList.getExtractorById(TRENDING_MUSIC, null)
        extractor.fetchPage()
        val page = extractor.initialPage
        // A refusal of YouTube Charts comes out of the extractor as an empty chart.
        if (page.items.isEmpty()) throw page.errors.firstOrNull() ?: IOException("YouTube Charts gave nothing")
        return pages(extractor) { (it as? StreamInfoItem)?.let(::track) }
    }

    override fun list(id: String): ListPage {
        // A mix is opened from the video it starts with.
        val url = if (id.startsWith(MIX_PREFIX)) "https://www.youtube.com/watch?v=${id.takeLast(VIDEO_ID_LENGTH)}&list=$id" else playlistUrl(id)
        val extractor = youtube.getPlaylistExtractor(url)
        extractor.fetchPage()
        return ListPage(
            title = extractor.name,
            cover = best(optional { extractor.thumbnails }.orEmpty()),
            author = optional { extractor.uploaderName }?.ifBlank { null },
            description = optional { extractor.description.content }?.ifBlank { null },
            trackCount = optional { extractor.streamCount }?.takeIf { it > 0 },
            tracks = pages(extractor, ::track),
        )
    }

    override fun artist(id: String): ArtistPage {
        val extractor = youtube.getChannelExtractor("https://www.youtube.com/channel/$id")
        extractor.fetchPage()
        val sections = extractor.tabs.mapNotNull { tab ->
            val kind = tab.contentFilters.firstOrNull()?.takeIf { it in MUSIC_TABS } ?: return@mapNotNull null
            ArtistSection(kind) {
                val content = youtube.getChannelTabExtractor(tab)
                content.fetchPage()
                pages(content) { item(it, isAlbum = kind == ChannelTabs.ALBUMS) }
            }
        }
        return ArtistPage(
            artistName(extractor.name), best(optional { extractor.avatars }.orEmpty()), best(optional { extractor.banners }.orEmpty()),
            optional { extractor.description }?.ifBlank { null }, sections,
        )
    }

    override fun stream(videoId: String): StreamPage {
        val extractor = youtube.getStreamExtractor(videoUrl(videoId))
        extractor.fetchPage()
        val live = extractor.streamType != StreamType.VIDEO_STREAM && extractor.streamType != StreamType.AUDIO_STREAM
        val uploader = optional { extractor.uploaderUrl }?.let(::channelId)
        val track = Track(
            id = videoId, title = extractor.name,
            artists = listOf(Artist(uploader.orEmpty(), artistName(extractor.uploaderName))),
            cover = image(best(optional { extractor.thumbnails }.orEmpty())),
            duration = extractor.length.takeIf { it > 0 && !live }?.times(1000),
            plays = optional { extractor.viewCount }?.takeIf { it >= 0 },
            description = optional { extractor.description.content }?.ifBlank { null },
        )
        val hls = if (live) optional { extractor.hlsUrl }?.ifBlank { null } else null
        val audio = if (hls != null) {
            listOf(Streamable.Source.Http(NetworkRequest(hls), type = Streamable.SourceType.HLS, title = "HLS", isLive = true))
        } else {
            original(extractor.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }).map(::source)
        }
        return StreamPage(track, audio)
    }

    /** Dubbed videos have one stream per language: only the original voice is offered. */
    private fun original(streams: List<AudioStream>): List<AudioStream> =
        streams.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }.ifEmpty { streams }
            .sortedByDescending { it.averageBitrate }.distinctBy { it.format to it.averageBitrate }

    private fun source(stream: AudioStream): Streamable.Source.Http {
        val codec = stream.codec.orEmpty()
        val name = when {
            codec.startsWith("opus", ignoreCase = true) -> "OPUS"
            codec.startsWith("mp4a", ignoreCase = true) -> "AAC"
            else -> stream.format?.getName().orEmpty()
        }
        return Streamable.Source.Http(NetworkRequest(stream.content), quality = stream.averageBitrate.coerceAtLeast(0), title = name)
    }

    private fun <I : InfoItem, T> pages(extractor: ListExtractor<I>, map: (I) -> T?): CatalogPage<T> {
        fun page(content: ListExtractor.InfoItemsPage<I>): CatalogPage<T> = CatalogPage(
            content.items.mapNotNull(map),
            if (content.hasNextPage()) ({ page(extractor.getPage(content.nextPage)) }) else null,
        )
        return page(extractor.initialPage)
    }

    private fun item(item: InfoItem, isAlbum: Boolean): EchoMediaItem? = when (item) {
        is StreamInfoItem -> track(item)
        is PlaylistInfoItem -> listId(item.url)?.let { id ->
            val cover = image(best(item.thumbnails))
            val author = item.uploaderName?.ifBlank { null }?.let { Artist(item.uploaderUrl?.let(::channelId).orEmpty(), artistName(it)) }
            val count = item.streamCount.takeIf { it > 0 }
            if (isAlbum) Album(id, item.name, cover = cover, artists = listOfNotNull(author), trackCount = count)
            else Playlist(id, item.name, isEditable = false, isPrivate = false, cover = cover, authors = listOfNotNull(author), trackCount = count)
        }
        is ChannelInfoItem -> channelId(item.url)?.let { Artist(it, artistName(item.name), cover = image(best(item.thumbnails)), isFollowable = false) }
        else -> null
    }

    private fun track(item: StreamInfoItem): Track? {
        val id = videoId(item.url) ?: return null
        val author = item.uploaderName?.ifBlank { null }?.let { Artist(item.uploaderUrl?.let(::channelId).orEmpty(), artistName(it)) }
        return Track(
            id = id, title = item.name, artists = listOfNotNull(author), cover = image(best(item.thumbnails)),
            duration = item.duration.takeIf { it > 0 }?.times(1000), plays = item.viewCount.takeIf { it >= 0 },
        )
    }

    /** Details that YouTube does not always give must not prevent the rest from being shown. */
    private fun <T> optional(read: () -> T?): T? = runCatching(read).getOrNull()

    companion object {
        const val MIX_PREFIX = "RD"
        /** Prefix of YouTube Music's own mix made from a song. */
        const val SONG_MIX = "RDAMVM"
        private const val VIDEO_ID_LENGTH = 11
        private const val TRENDING_MUSIC = "trending_music"
        private const val TOPIC = " - Topic"
        private const val COVER_PIXELS = 544
        private val MUSIC_TABS = setOf(ChannelTabs.TRACKS, ChannelTabs.VIDEOS, ChannelTabs.ALBUMS, ChannelTabs.PLAYLISTS)
        private val VIDEO_ID = Regex("(?:[?&]v=|youtu\\.be/|/shorts/|/live/)([A-Za-z0-9_-]{11})")
        private val LIST_ID = Regex("[?&]list=([A-Za-z0-9_-]{10,})")
        private val CHANNEL_ID = Regex("/channel/(UC[A-Za-z0-9_-]{22})")
        private val GOOGLE_SIZE = Regex("=w\\d+-h\\d+")

        fun videoUrl(id: String) = "https://music.youtube.com/watch?v=$id"
        fun playlistUrl(id: String) = "https://music.youtube.com/playlist?list=$id"
        fun channelUrl(id: String) = "https://music.youtube.com/channel/$id"

        internal fun videoId(url: String): String? = VIDEO_ID.find(url)?.groupValues?.get(1)
        internal fun listId(url: String): String? = LIST_ID.find(url)?.groupValues?.get(1)
        internal fun channelId(url: String): String? = CHANNEL_ID.find(url)?.groupValues?.get(1)

        /** Channels that YouTube makes for artists are called "Name - Topic". */
        internal fun artistName(name: String) = name.removeSuffix(TOPIC)

        internal fun best(images: List<Image>): String? = images.maxByOrNull { it.width.coerceAtLeast(0) }?.url?.let(::sharp)

        /** Covers of YouTube Music come at the size named in their address, 120 pixels in the lists. */
        internal fun sharp(url: String): String = GOOGLE_SIZE.replace(url, "=w$COVER_PIXELS-h$COVER_PIXELS")

        /** Cropped to a square: the pictures of videos are wide. */
        internal fun image(url: String?): ImageHolder? = url?.toImageHolder(crop = true)
    }
}
