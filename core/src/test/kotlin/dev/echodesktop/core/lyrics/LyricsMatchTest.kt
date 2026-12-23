package dev.echodesktop.core.lyrics

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.lyrics.LyricsMatch.Result
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class LyricsMatchTest {
    private fun check(title: String, artist: String?, foundTitle: String, foundArtist: String?, source: String = "Genius") = LyricsMatch.check(
        Track("t", title, artists = listOfNotNull(artist?.let { Artist("a", it) })), Lyrics("l", foundTitle, foundArtist), source,
    )

    @Test
    fun `the same song is recognised through the usual differences in writing`() {
        listOf(
            check("Paper Boats", "The Lanterns", "Paper Boats", "Lanterns"),
            check("Paper Boats (feat. Someone) [2011 Remaster]", "The Lanterns", "Paper Boats", "The Lanterns & Someone"),
            check("Paper Boats", "The Lanterns", "Paper Boats (Live at the Harbour)", "The Lanterns"),
            check("Paper Boats - Remastered 2011", "The Lanterns", "Paper Boats", "The Lanterns"),
            check("Été à l’océan", "Zoé", "Ete a l'ocean", "Zoe"),
            check("Rock 'n' Roll Boats", "The Lanterns", "Rock'n'Roll Boats", "The Lanterns"),
            check("The Lanterns - Paper Boats (Official Video)", "Some Channel", "Paper Boats", "The Lanterns"),
            check("Paper Boats", "TheLanternsVEVO", "Paper Boats", "The Lanterns"),
            check("Paper Boats", "The Lanterns", "[German Translation] The Lanterns - Paper Boats (Deutsch)", "Genius Translation"),
            check("Paper Boats", "The Lanterns", "Paper Boats", "Better Lyrics • TTML", source = "Better Lyrics"),
            check("Paper Boats", null, "Paper Boats", "The Lanterns"),
            check("Paper Boats", "The Lanterns", "", null),
            check("紙の船", "The Lanterns", "Kami no Fune", "The Lanterns"),
            check("紙の船", "提灯", "紙の船 (Live)", "提灯"),
            check("?", "The Lanterns", "Question Mark", "The Lanterns"),
        ).forEachIndexed { i, result -> assertEquals(Result.Same, result, "case $i") }
    }

    @Test
    fun `other songs and other texts are told apart`() {
        assertEquals(Result.Unrelated, check("Paper Boats", "The Lanterns", "The Merchant's Garden, Act 1", "An Old Playwright"))
        assertEquals(Result.Unrelated, check("Paper Boats", "The Lanterns", "Stone Bridges", "The Lanterns"))
        assertEquals(Result.Unrelated, check("The Boat", "The Lanterns", "The Garden", "The Lanterns"))
        assertEquals(Result.Unrelated, check("Paper Boats", "The Lanterns", "紙の船", "Somebody"))
        assertEquals(Result.OtherArtist, check("Hello", "The Lanterns", "Hello", "The Harbours"))
    }
}
