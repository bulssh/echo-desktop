package dev.echodesktop.core.lyrics.voice

import dev.brahmkshatriya.echo.common.models.Lyrics
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.ln
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsFollowerTest {
    private val frameMs = 35.0
    private val text = listOf(
        "The lantern sways above the door", "And every boat comes home once more", "The tide goes out and leaves the sand",
        "A letter written in your hand", "We counted all the northern stars", "And played the songs on old guitars", "Until the morning found us there",
        "With salt and silver in our hair",
    )

    /** Sounds of [lines] sung one after the other, each sound for 3 frames, with [gap] frames of music between two lines. */
    private fun sing(lines: List<String>, gap: Int = 30): Pair<List<FloatArray>, List<Long>> {
        val frames = mutableListOf<FloatArray>()
        val starts = mutableListOf<Long>()
        fun hear(sound: Int, times: Int) = repeat(times) { frames += FloatArray(Phonemes.CLASSES) { if (it == sound) ln(0.99f) else ln(0.01f / (Phonemes.CLASSES - 1)) } }
        for (line in lines) {
            hear(Phonemes.SILENCE, gap)
            starts += (frames.size * frameMs).toLong()
            line.split(' ').forEach { word -> Phonemes.of(word, SungLanguage.English).forEach { hear(it, 3); hear(Phonemes.SILENCE, 1) } }
        }
        hear(Phonemes.SILENCE, 300)
        return frames to starts
    }

    private fun plain(lines: List<String>) = lines.map { Lyrics.Item(it, -1, -1) }

    private fun follower(lines: List<Lyrics.Item>) = LyricsFollower.of(lines, frameMs)!!

    @Test
    fun `lines without any time find theirs, with their words`() {
        val (sounds, starts) = sing(text)
        val shown = listOf("[Verse 1]") + text.take(4) + "" + "[Chorus]" + text.drop(4)
        val heard = assertNotNull(follower(plain(shown)).apply { add(sounds) }.heard(ended = true))
        assertEquals(shown, heard.lines.map { it.text })
        val sung = heard.lines.filter { it.text in text }
        sung.zip(starts).forEach { (line, start) -> assertTrue(abs(line.startTime - start) < 150, "${line.text}: ${line.startTime}, sung at $start") }
        assertTrue(heard.words.zip(heard.lines).filter { it.second.text in text }.all { (words, line) -> words.size > 3 && words.joinToString("") { it.text } == line.text })
        // Never lit before what comes next: the title of a part goes with its first line.
        assertEquals(sung[4].startTime, heard.lines[6].startTime)
        assertTrue(heard.lines.zipWithNext().all { (a, b) -> a.startTime <= b.startTime })
    }

    @Test
    fun `the beginning is placed while the song goes on`() {
        val (sounds, starts) = sing(text)
        val follower = follower(plain(text))
        follower.add(sounds.take(sounds.size * 2 / 3))
        val heard = assertNotNull(follower.heard(ended = false))
        assertTrue(abs(heard.lines[0].startTime - starts[0]) < 150)
        assertEquals(-1, heard.lines.last().startTime)
        follower.add(sounds.drop(sounds.size * 2 / 3))
        assertTrue(follower.heard(ended = true)!!.lines.all { it.startTime >= 0 })
    }

    @Test
    fun `the lyrics of another song are refused`() {
        val other = listOf("Paper planes across the river", "Nothing here will last forever", "Seven winters, seven rooms", "Dust and summer, broken brooms", "Call me when the city sleeps", "Every promise that it keeps", "Yellow taxis in the rain", "Never coming back again")
        val follower = follower(plain(other)).apply { add(sing(text).first) }
        assertNull(follower.heard(ended = false))
        assertNull(follower.heard(ended = true))
    }

    @Test
    fun `a line that is not sung keeps no time and does not disturb the others`() {
        val (sounds, starts) = sing(text)
        val extra = "Somebody whispered something wonderful yesterday"
        val heard = assertNotNull(follower(plain(text.take(4) + extra + text.drop(4))).apply { add(sounds) }.heard(ended = true))
        assertEquals(-1, heard.lines[4].startTime)
        assertTrue(abs(heard.lines[5].startTime - starts[4]) < 150)
    }

    @Test
    fun `timed lines get their words as soon as they are over, and lines all late are moved`() {
        val (sounds, starts) = sing(text)
        val late = text.mapIndexed { i, line -> Lyrics.Item(line, starts[i] + 400, starts.getOrElse(i + 1) { starts[i] + 5_000 } + 400) }
        val follower = follower(late)
        follower.add(sounds.take(sounds.size / 2))
        val early = assertNotNull(follower.heard(ended = false))
        assertTrue(early.words.first().isNotEmpty() && early.words.last().isEmpty())
        follower.add(sounds.drop(sounds.size / 2))
        follower.heard(ended = true)!!.words.forEachIndexed { i, words -> assertTrue(abs(words.first().startTime - starts[i]) < 150, "line $i at ${words.first().startTime}, sung at ${starts[i]}: $starts") }
    }

    @Test
    fun `nothing for another alphabet`() = assertNull(LyricsFollower.of(plain(listOf("静かな夜", "夜の歌")), frameMs))
}
