package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnAirTest {
    @TempDir lateinit var dir: File

    private fun parse(text: String) = OnAirSong.parse(text, listOf("Harbour FM", "Harbour FM 98.4", null, ""))
    private fun said(text: String) = parse(text)?.let { it.artist to it.title }

    @Test
    fun `artist and title are told apart`() {
        assertEquals("The Lanterns" to "Paper Boats", said("The Lanterns - Paper Boats"))
        assertEquals("The Lanterns" to "Paper Boats", said("  The Lanterns  –  Paper\u0000 Boats \n"))
        assertEquals("Jay-Z" to "Half-Light", said("Jay-Z - Half-Light"))
        assertEquals("The Lanterns" to "Paper Boats - Live", said("The Lanterns - Paper Boats - Live"))
        assertEquals("Salt & Tide" to "Don't", said("Salt &amp; Tide - Don&#39;t"))
        assertEquals("The Lanterns" to "Paper Boats", said("Harbour FM - The Lanterns - Paper Boats"))
        assertEquals("The Lanterns" to "Paper Boats", said("The Lanterns - Paper Boats - HARBOUR FM"))
        assertEquals("The Lanterns" to "Paper Boats", said("The Lanterns - text=\"Paper Boats\" song_spot=\"M\" MediaBaseId=\"1\""))
        assertEquals("1999" to "1979", said("1999 - 1979"))
        assertEquals("The Lanterns" to "Paper Boats", said("The Lanterns - Paper Boats §7838065"))
        for (code in listOf("nrjaudio_680809 - nrjaudio_680809", "5719 - 5719", "9999999 - 9999999")) assertNull(said(code), code)
        assertEquals("東京" to "夜", said("東京 - 夜"))
    }

    @Test
    fun `a text that cannot be told apart is shown as it is`() {
        assertEquals(null to "The morning show with Ada", said("The morning show with Ada"))
        assertEquals(null to "Paper Boats", said(" - Paper Boats"))
        assertEquals(null to "The Lanterns-Paper Boats", said("The Lanterns-Paper Boats"))
        assertEquals(null to "The best of jazz", said("Harbour FM - The best of jazz"))
        assertEquals(null to "The best of jazz", said("Harbour Radio - The best of jazz"))
    }

    @Test
    fun `the name of the station, adverts and empty texts are no song`() {
        for (text in listOf(
            "", " ", "-", " - ", "...", "harbour fm", "Harbour FM 98.4", "Harbour FM - Harbour FM", "Unknown - Unknown", "Publicité", "ADVERTISEMENT",
            "https://example.org/listen", "www.example.org", "287815 - 404954", "9999999 - 9999999", "Radio Harbour", "Harbour FM - text=\"\" song_spot=\"T\"",
        )) assertNull(parse(text), text)
    }

    @Test
    fun `any text is accepted`() {
        val random = Random(7)
        val signs = "ab -–\"'&;=~[]\u0000\uFFFD\uD83Dé東\n"
        repeat(5_000) { OnAirSong.parse(String(CharArray(random.nextInt(60)) { signs[random.nextInt(signs.length)] }), listOf("a")) }
        assertTrue(parse("x".repeat(100_000))!!.title.length <= 300)
    }

    private fun track(title: String, artist: String, cover: String? = null) = Track("$title$artist", title, artists = listOf(Artist(artist, artist)), cover = cover?.toImageHolder())

    @Test
    fun `a music service gives the cover, the spelling and the order`() {
        val known = listOf(track("Paper Boats", "Someone Else", "https://example.org/no.jpg"), track("Paper Boats", "The Lanterns"), track("Paper Boats", "The Lanterns", "https://example.org/yes.jpg"))
        val cover = "https://example.org/yes.jpg".toImageHolder()
        for (text in listOf("THE LANTERNS - PAPER BOATS", "Paper boats - the lanterns")) {
            val song = parse(text)!!.completedWith(known)
            assertEquals(listOf("The Lanterns", "Paper Boats", cover), listOf(song.artist, song.title, song.cover))
            assertEquals(text, song.text)
        }
        // What the service does not write the same way stays as announced.
        val guest = parse("The Lanterns feat. Ada - Paper Boats (Radio Edit)")!!.completedWith(known)
        assertEquals(listOf("The Lanterns feat. Ada", "Paper Boats (Radio Edit)", cover), listOf(guest.artist, guest.title, guest.cover))
        val other = parse("Nobody - Paper Boats")!!
        assertEquals(other, other.completedWith(known))
    }

    @Test
    fun `heard songs are kept once per play, with what is learnt later`() {
        val file = File(dir, "heard.json")
        val heard = HeardSongs(file, max = 3)
        val station = QueueItem("radio", Track("s1", "Harbour FM"))
        val other = QueueItem("radio", Track("s2", "Radio Lantern"))
        val song = parse("The Lanterns - Paper Boats")!!
        heard.add(song, station, 0)
        heard.add(song, other, 1_000)
        heard.add(song, station, 60_000) // Connected again.
        assertEquals(2, heard.items.value.size)
        heard.add(song, station, 3_600_000) // Played again later.
        assertEquals(3, heard.items.value.size)
        assertNull(heard.known(song.text))
        heard.complete(song.copy(cover = "https://example.org/a.jpg".toImageHolder()))
        heard.add(parse("A - B")!!, station, 3_700_000)
        val read = HeardSongs(file).items.value
        assertEquals(listOf("B", "Paper Boats", "Paper Boats"), read.map { it.song.title })
        assertEquals("https://example.org/a.jpg".toImageHolder(), HeardSongs(file).known(song.text)?.cover)
        file.writeText("{broken")
        assertTrue(HeardSongs(file).items.value.isEmpty())
    }
}
