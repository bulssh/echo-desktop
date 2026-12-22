package dev.echodesktop.core.playback.mix

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TrackMixSessionTest {
    private fun track(id: String, title: String, artist: String) = Track(id, title, artists = listOf(Artist("ar-$artist", artist)))
    private fun cand(id: String, title: String, artist: String, ext: String = "music", rank: Int = 0) =
        MixCandidate(ext, track(id, title, artist), MixSource.Radio, rank)

    private fun session() = TrackMixSession(cand("seed", "Seed", "Zed"), random = Random(1))

    @Test
    fun `seed and duplicates are never picked twice`() {
        val s = session()
        s.addCandidates(listOf(cand("seed2", "Seed (Remastered)", "Zed"), cand("a", "Alpha", "Ann"), cand("a2", "Alpha", "Ann")))
        val picks = s.nextBatch(5).map { it.track.title }
        assertEquals(listOf("Alpha"), picks)
    }

    @Test
    fun `same artist waits for other artists in between`() {
        val s = session()
        s.addCandidates(listOf(cand("1", "One", "Ann"), cand("2", "Two", "Ann"), cand("3", "Three", "Bob"), cand("4", "Four", "Cid"), cand("5", "Five", "Dan")))
        val artists = s.nextBatch(4).map { it.track.artists.first().name }
        assertEquals(4, artists.size)
        assertNotEquals(artists[0], artists[1])
    }

    @Test
    fun `local file wins over the same song on a service`() {
        val s = session()
        s.addCandidates(listOf(cand("s", "Alpha", "Ann"), cand("l", "Alpha", "Ann", ext = "offline")))
        assertEquals("offline", s.next()?.extensionId)
    }

    @Test
    fun `a dead end still returns tracks once cooldowns relax`() {
        val s = session()
        s.addCandidates(listOf(cand("1", "One", "Ann"), cand("2", "Two", "Ann")))
        assertTrue(s.nextBatch(2).size == 2)
    }

    @Test
    fun `an early skip pushes the skipped artist down`() {
        // Each artist has many equal tracks; after a skip of Ann, Bob must dominate the next picks.
        val s = TrackMixSession(cand("seed", "Seed", "Zed"), TrackMixConfig(artistGap = 0, albumGap = 0), random = Random(3))
        s.addCandidates((1..20).flatMap { listOf(cand("a$it", "Ann $it", "Ann"), cand("b$it", "Bob $it", "Bob")) })
        s.onSkipped(cand("a0", "Ann 0", "Ann"))
        val picks = s.nextBatch(10)
        assertTrue(picks.count { it.track.artists.first().name == "Bob" } >= 8, picks.map { it.track.title }.toString())
    }

    @Test
    fun `a listened pick becomes the next expansion seed`() {
        val s = session()
        val pick = cand("1", "One", "Ann")
        s.onCompleted(pick)
        assertEquals("1", s.nextExpansionSeed().track.id)
        assertEquals("seed", s.nextExpansionSeed().track.id)
    }

    @Test
    fun `titles are matched across sources despite versions and accents`() {
        val a = TrackFeatures.of(track("x", "Été (Remastered 2011)", "Zoé"))
        val b = TrackFeatures.of(track("y", "Ete - 2011 Remaster", "Zoe"))
        assertEquals(a.key, b.key)
    }
}
