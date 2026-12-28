package dev.echodesktop.youtube

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SameRecordingTest {
    private fun track(title: String, artist: String = "The Band", seconds: Long? = 200) =
        Track("x", title, artists = listOf(Artist("", artist)), duration = seconds?.times(1000))

    private fun same(a: Track, b: Track) = SameRecording.check(a, b) && SameRecording.check(b, a)

    @Test
    fun `the same recording is known under its other spellings`() {
        assertTrue(same(track("Song"), track("SONG", seconds = 202)))
        assertTrue(same(track("Été d'or (feat. Someone)"), track("Ete dor")))
        assertTrue(same(track("Song (2011 Remaster)"), track("Song - Remastered 2011")))
        assertTrue(same(track("Song"), track("Song (Album Version)")))
        assertTrue(same(track("Song", "The Band"), track("Song", "The Band & Guest")))
        assertTrue(same(track("Song (Live)"), track("Song (live)")))
    }

    @Test
    fun `another version, another artist or another length is refused`() {
        assertFalse(same(track("Song"), track("Song (Live)")))
        assertFalse(same(track("Song"), track("Song (Someone Remix)")))
        assertFalse(same(track("Song (Radio Edit)"), track("Song")))
        assertFalse(same(track("Song"), track("Song Two")))
        assertFalse(same(track("Song"), track("Song", "Karaoke Stars")))
        assertFalse(same(track("Song"), track("Song", seconds = 215)))
        assertFalse(same(track("Song"), track("Song", seconds = null)))
        assertFalse(same(track("Song", ""), track("Song", "")))
        assertFalse(same(track("..."), track("???")))
    }
}
