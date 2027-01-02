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
    fun `at the same quality, a stream with texts comes before one cut in pieces`() {
        val both = listOf(station("1", "Harbour", "https://a.example/one.m3u8", codec = "AAC", hls = 1), station("2", "Harbour", "https://a.example/one.mp3"))
        assertEquals(listOf("https://a.example/one.mp3", "https://a.example/one.m3u8"), RadioStation.track(both).servers.map { it.id })
    }

    @Test
    fun `its name says nothing of the stream`() =
        assertEquals(listOf("Harbour", "Harbour (98)", "Harbour", "Harbour (Paris)", "Harbour", "(mp3)"), listOf("Harbour (AAC 192)", "Harbour (98)", "Harbour (hifi + metadata)", "Harbour (Paris)", "Harbour [128k]", "(mp3)").map { RadioStation.track(listOf(station("1", it, "https://a.example/"))).title })

    @Test
    fun `a favourite is still recognised`() = assertEquals("3", RadioStation.track(harbour, setOf("x", "3")).id)

    @Test
    fun `the pages of the extension too show each station once`() {
        val plain = harbour.map { RadioStation.track(listOf(it)).copy(subtitle = null).toShelf() }
        val other: Shelf = Shelf.Category("c", "Category")
        val shown = RadioStation.tidy(listOf(other) + plain, emptySet())
        assertEquals(listOf(null, "1"), shown.map { ((it as? Shelf.Item)?.media as? Track)?.id })
    }

    @Test
    fun `an entry out of reach gives way to the others`() {
        val (first, second) = harbour.drop(1).map { RadioStation.track(listOf(it)).copy(subtitle = null) }
        val lost = first.copy(subtitle = "Last Check: Offline")
        fun shown(vararg tracks: Track) = RadioStation.tidy(tracks.map { it.toShelf() }, emptySet()).map { ((it as Shelf.Item).media as Track).let { t -> t.id to t.subtitle } }
        assertEquals(listOf("3" to "192 kbps"), shown(lost, second))
        assertEquals(listOf("2" to "Last Check: Offline"), shown(lost, second.copy(subtitle = lost.subtitle)))
    }

    @Test
    fun `the icon of a group is not that of its stations`() {
        fun own(site: String, name: String) = RadioStation.isOwnSite(site, name, "FR")
        assertEquals(listOf(false, false, true, true, false), listOf(
            own("https://www.radiofrance.example/one", "One"), own("https://www.radiofrance.example/inter", "France Inter"),
            own("https://www.lantern.example/live/now", "Radio Lantern"), own("https://group.example/", "Harbour"), own("", "Harbour"),
        ))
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

    @Test
    fun `the logo of a social network is not that of a station`() {
        val only = station("1", "Harbour", "https://a.example/", "https://www.facebook.com/harbour/", logo = "https://www.facebook.com/favicon.ico")
        assertEquals(null, RadioStation.track(listOf(only)).cover)
        assertEquals(
            listOf(true, true, false, false, false),
            listOf("https://static.xx.fbcdn.net/rsrc.php/a.ico", "https://x.com/favicon.ico", "https://scontent-cdg4-1.xx.fbcdn.net/v/logo.jpg", "https://netflix.com/a.png", "https://pbs.twimg.com/profile_images/1/a.jpg").map(SiteIcons::isOfNetwork),
        )
    }

    @Test
    fun `a favourite kept under its first name is shown without the stream`() =
        assertEquals("Harbour", RadioStation.named(station("1", "Harbour", "https://a.example/").let { RadioStation.track(listOf(it)).copy(title = "Harbour (128.mp3)") }).title)
}
