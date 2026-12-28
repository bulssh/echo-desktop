package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.util.Locale
import kotlin.system.measureTimeMillis
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real YouTube, to notice when they change: ./gradlew :youtube:test -Pecho.liveYoutube */
@EnabledIfSystemProperty(named = "echo.liveYoutube", matches = "true")
class LiveYoutubeTest {
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        chain.proceed(chain.request()).also { if (it.request.url.host.startsWith("charts")) println("LIVE charts answer ${it.code}: ${it.peekBody(CHART_SAMPLE).string().replace(Regex("\\s+"), " ")}") }
    }.build()
    private val catalog = NewPipeCatalog(http, Locale.US)
    private val music = YoutubeMusic(catalog)
    private fun search(kind: SearchKind): List<EchoMediaItem> = catalog.search(QUERY, kind).items

    private fun check(name: String, block: suspend () -> Any?) = Executable {
        var result: Any? = null
        val ms = measureTimeMillis { result = runCatching { runBlocking { block() } }.onFailure { println("LIVE $name FAILED: $it") }.getOrThrow() }
        println("LIVE $name: $result ($ms ms)")
    }

    @Test
    fun everything() {
        assertAll(
            *SearchKind.entries.map { kind -> check("search $kind") { search(kind).also { assertTrue(it.isNotEmpty()) }.size } }.toTypedArray(),
            check("suggestions") { catalog.suggestions(QUERY).also { assertTrue(it.isNotEmpty()) }.size },
            check("trending") { catalog.trending().items.also { assertTrue(it.isNotEmpty()) }.size },
            check("album") { music.loadTracks(music.loadAlbum(search(SearchKind.Albums).first() as Album)).loadAll().also { assertTrue(it.size > 1) }.size },
            check("playlist") { music.loadPlaylist(search(SearchKind.Playlists).first() as Playlist).trackCount },
            check("artist") {
                val shelves = music.loadFeed(search(SearchKind.Artists).first() as Artist).loadAll()
                assertTrue(shelves.isNotEmpty())
                shelves.map { it.id to (it as Shelf.Lists<*>).list.size }
            },
            check("recordings of another service") {
                val known = listOf("One More Time" to 320L, "Harder, Better, Faster, Stronger" to 226L, "Around the World" to 429L)
                val matched = known.count { (title, seconds) ->
                    val wanted = Track("x", title, artists = listOf(Artist("", "Daft Punk")), duration = seconds * 1000)
                    catalog.search("$title Daft Punk", SearchKind.Songs).items.filterIsInstance<Track>().any { SameRecording.check(wanted, it) }
                }
                assertEquals(known.size, matched)
            },
            check("mix") { music.loadTracks(music.radio(search(SearchKind.Songs).first(), null)).loadAll().also { assertTrue(it.size > 10) }.size },
        )
    }

    /** The first address must play: a refusal costs seconds at each track. */
    @Test
    fun `the first address of each track plays`() {
        assertAll(search(SearchKind.Songs).filterIsInstance<Track>().take(3).mapIndexed { i, track ->
            check("stream $i") {
                val loaded = music.loadTrack(track, false)
                val media = music.loadStreamableMedia(loaded.servers.first(), false) as Streamable.Media.Server
                media.sources.map { source ->
                    val request = (source as Streamable.Source.Http).request
                    // A piece at the start and one far in the file: some refusals only come after the first megabyte.
                    val codes = listOf("bytes=0-65535", "bytes=1500000-1600000").map { range ->
                        http.newCall(Request.Builder().url(request.url).header("Range", range).build()).execute().use { it.body.bytes(); it.code }
                    }
                    assertEquals(listOf(206, 206), codes, source.title)
                    "${source.title} ${source.quality}"
                }
            }
        })
    }

    private companion object {
        const val CHART_SAMPLE = 6000L
        const val QUERY = "Daft Punk"
    }
}
