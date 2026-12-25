package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track

/** One page of a list, and how to get the next one. */
class CatalogPage<out T>(val items: List<T>, val next: (() -> CatalogPage<T>)? = null)

/** What can be searched on YouTube Music, and videos of YouTube itself. */
enum class SearchKind { Songs, Albums, Artists, Playlists, Videos }

class ArtistPage(val name: String, val cover: String?, val banner: String?, val description: String?, val sections: List<ArtistSection>)

/** A tab of an artist's channel; its content is only asked for when it is shown. */
class ArtistSection(val id: String, val load: () -> CatalogPage<EchoMediaItem>)

class ListPage(val title: String, val cover: String?, val author: String?, val description: String?, val trackCount: Long?, val tracks: CatalogPage<Track>)

class StreamPage(val track: Track, val audio: List<Streamable.Source.Http>)

/** What the application asks of YouTube. The calls block: use them off the interface thread. */
interface YoutubeCatalog {
    fun search(query: String, kind: SearchKind): CatalogPage<EchoMediaItem>
    fun suggestions(query: String): List<String>
    fun trending(): CatalogPage<Track>

    /** An album or a playlist, both lists for YouTube; also an endless mix (ids starting with RD). */
    fun list(id: String): ListPage
    fun artist(id: String): ArtistPage
    fun stream(videoId: String): StreamPage
}
