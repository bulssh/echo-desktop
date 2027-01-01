package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.ui.components.initials
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class RadioStationTest {
    @BeforeEach fun english() = I18n.select("en")

    private fun station(id: String, name: String, address: String, home: String = "", country: String = "FR", codec: String = "MP3", bitrate: Int = 128, clicks: Int = 0, logo: String = "", hls: Int = 0) =
        RadioStation(id, name, address, home, logo, "", codec, bitrate, hls, country, clicks)

    /** As the users of the service wrote them: one station, many entries. */
    private val harbour = listOf(
        station("1", "Harbour One", "http://direct.harbour.example/mid.mp3", "https://www.group.example/harbour", clicks = 9),
        station("2", "Harbour One", "https://ice.group.example/hifi.aac", "https://www.group.example/harbour", codec = "AAC", bitrate = 192, clicks = 5, logo = "https://pictures.example/h.svg"),
        station("3", "harbour one", "http://ice.group.example/hifi.aac", codec = "AAC", bitrate = 192),
        station("4", "Harbour one icecast", "https://ice.group.example/hifi.aac?id=me", codec = "AAC", bitrate = 192),
        station("5", "Harbour One (hifi)", "https://live.group.example/one.m3u8", "http://www.harbour.example", codec = "AAC", bitrate = 0, hls = 1, country = ""),
    )

    private fun ids(stations: List<RadioStation>) = RadioStation.grouped(stations).map { group -> group.map { it.id } }

    @Test
    fun `the entries of one station are one station`() = assertEquals(listOf(listOf("1", "2", "3", "4", "5")), ids(harbour))

    @Test
    fun `other stations stay apart`() {
        val others = listOf(
            station("a", "Harbour One Jazz", "https://ice.group.example/jazz.aac", "https://www.group.example/harbour"),
            station("b", "Harbour One", "https://ice.north.example/1", "https://harbour.north.example", country = "FI"),
            station("c", "Harbour One", "https://host.example/c", "https://c.example"),
            station("d", "Harbour One", "https://host.example/d", "https://d.example"),
            station("e", "Harbour Two", "https://host.example/play?mount=e"),
            station("f", "Harbour Two", "https://host.example/play?mount=f", country = "DE"),
        )
        assertEquals(listOf(listOf("1", "2", "3", "4", "5")) + others.map { listOf(it.id) }, ids(harbour + others))
    }

    @Test
    fun `its track has each stream once, the best first, and the logo of another entry`() {
        val track = RadioStation.track(harbour)
        assertEquals("1", track.id)
        assertEquals("France · AAC 192 kbps", track.subtitle)
        assertEquals(listOf("https://ice.group.example/hifi.aac", "http://direct.harbour.example/mid.mp3", "https://live.group.example/one.m3u8"), track.servers.map { it.id })
        assertEquals(listOf("AAC 192 kbps", "MP3 128 kbps", "AAC · HLS"), track.servers.map { it.title })
        assertEquals("https://pictures.example/h.svg", (track.cover as dev.brahmkshatriya.echo.common.models.ImageHolder.NetworkRequestImageHolder).request.url)
    }

    @Test
    fun `a favourite is still recognised`() = assertEquals("3", RadioStation.track(harbour, setOf("x", "3")).id)

    @Test
    fun `the pages of the extension too show each station once`() {
        val plain = harbour.map { RadioStation.track(listOf(it)).copy(subtitle = null).toShelf() }
        val other: Shelf = Shelf.Category("c", "Category")
        val shown = RadioStation.tidy(listOf(other) + plain, emptySet())
        // Without the site nor the country, only what the addresses tell.
        assertEquals(listOf(null, "1", "2"), shown.map { ((it as? Shelf.Item)?.media as? Track)?.id })
    }

    @Test
    fun `initials of a station without a logo`() =
        assertEquals(listOf("HO", "FIP", "H", "9Z", "♪"), listOf("Harbour One FM", "FIP", "Harbour", "98 zéro", " - ").map(::initials))

    @Test
    fun `the icons of a site, the largest first`() {
        val page = """<link rel="icon" sizes="32x32" href="/small.png"><LINK href='logo.svg' rel="shortcut icon"><link rel="stylesheet" href="a.css">
            <link rel="apple-touch-icon" sizes="192x192" href="https://cdn.example/a.png?x=1&amp;y=2"/>"""
        assertEquals(
            listOf("https://cdn.example/a.png?x=1&y=2", "https://one.example/live/logo.svg", "https://one.example/small.png", "https://one.example/apple-touch-icon.png", "https://one.example/favicon.ico"),
            SiteIcons.icons(page, "https://one.example/live/".toHttpUrl()),
        )
    }
}
