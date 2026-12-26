package dev.echodesktop.app.ui.components

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import org.junit.jupiter.api.Test
import kotlin.math.hypot
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MissingCoversTest {
    private fun picture(colour: (x: Int, y: Int) -> Int) = IntArray(32 * 32) { colour(it % 32, it / 32) or (0xFF shl 24) }

    private fun track(id: String, title: String, artist: String, album: String) =
        Track(id, title, artists = listOf(Artist(artist, artist)), album = Album(album, album))

    @Test
    fun `the grey disc is recognised`() {
        assertTrue(MissingCovers.isGreyDisc(picture { x, y -> if (hypot(x - 15.5, y - 15.5) in 6.0..7.0) 0xBEBEBF else 0xE9E8ED }))
    }

    @Test
    fun `real pictures stay, white or grey ones too`() {
        assertFalse(MissingCovers.isGreyDisc(picture { _, _ -> 0xFFFFFF }))
        assertFalse(MissingCovers.isGreyDisc(picture { x, _ -> x * 8 * 0x010101 }))
        assertFalse(MissingCovers.isGreyDisc(picture { x, y -> if (x in 14..17 && y in 14..17) 0xC02020 else 0xE9E8ED }))
    }

    @Test
    fun `another edition of the song is used, never another song`() {
        val wanted = track("1", "Harbour Lights (Remastered 2011)", "The Lamps", "Best of (2011 Remaster)")
        val single = track("2", "Harbour Lights", "The Lamps", "Harbour")
        val sameAlbum = track("3", "Harbour Lights", "The Lamps", "Best of")
        val others = listOf(track("4", "Harbour Lights", "Another Band", "Covers"), track("5", "Harbour Nights", "The Lamps", "Best of"), Album("6", "Harbour Lights"))
        assertEquals(listOf("3", "2"), MissingCovers.same(wanted, others + single + sameAlbum).map { it.id })
    }

    @Test
    fun `a video is not a cover`() {
        val wanted = track("1", "Harbour Lights", "The Lamps", "Harbour")
        val video = wanted.copy(id = "2", type = Track.Type.VideoSong)
        assertEquals(emptyList(), MissingCovers.same(wanted, listOf(video)))
    }
}
