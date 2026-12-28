package dev.echodesktop.services

import dev.brahmkshatriya.echo.common.clients.LyricsClient
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.lyrics.toLines
import dev.echodesktop.services.deezer.DeezerCatalog
import dev.echodesktop.services.lyrics.BetterLyrics
import dev.echodesktop.services.lyrics.GeniusLyrics
import dev.echodesktop.services.lyrics.LrclibLyrics
import dev.echodesktop.services.radio.RadioBrowser
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import kotlin.test.assertTrue

/** The real services, to notice when they change: ./gradlew :services:test -Pecho.liveServices */
@EnabledIfSystemProperty(named = "echo.liveServices", matches = "true")
class LiveServicesTest {
    private val http = OkHttpClient()
    private val track = Track("t", "One More Time", artists = listOf(Artist("a", "Daft Punk")), duration = 320_000)

    private val deezer = DeezerCatalog(http, { null })

    private fun check(name: String, block: suspend () -> Any?): DynamicTest = dynamicTest(name) {
        println("LIVE $name: ${runCatching { runBlocking { block() } }.onFailure { println("LIVE $name FAILED: $it") }.getOrThrow()}")
    }

    /** What is found and how long it is: the text itself is not printed. */
    private fun lyrics(name: String, client: LyricsClient) = check(name) {
        val all = client.searchTrackLyrics("music", track).loadAll()
        assertTrue(all.isNotEmpty(), "nothing found")
        val lines = client.loadLyrics(all.first()).lyrics?.toLines().orEmpty()
        assertTrue(lines.size > 5, "only ${lines.size} lines")
        "${all.first().title} / ${all.first().subtitle}: ${lines.size} lines, timed: ${lines.any { it.startTime >= 0 }}"
    }

    @TestFactory
    fun services() = listOf(
        lyrics("Better Lyrics", BetterLyrics(http)),
        lyrics("LRCLIB", LrclibLyrics(http)),
        lyrics("Genius", GeniusLyrics(http)),
        check("Deezer home") { deezer.loadHomeFeed().loadAll().also { assertTrue(it.size > 3) }.map { it.id } },
        check("Deezer search") { deezer.loadSearchFeed("Daft Punk").run { getPagedData(tabs.first()).pagedData.loadAll() }.also { assertTrue(it.size == 4) }.map { it.id } },
        check("Deezer album") { deezer.loadTracks(deezer.loadAlbum(Album("302127", ""))).loadAll().also { assertTrue(it.size > 5) }.size },
        check("Deezer artist") { deezer.loadFeed(Artist("27", "")).loadAll().also { assertTrue(it.isNotEmpty()) }.map { it.id } },
        check("Deezer mix") { deezer.loadTracks(deezer.radio(Artist("27", ""), null)).loadAll().also { assertTrue(it.isNotEmpty()) }.size },
        check("Radio Browser") { RadioBrowser(http).loadSearchFeed("fip").loadAll().also { assertTrue(it.isNotEmpty()) }.size },
    )
}
