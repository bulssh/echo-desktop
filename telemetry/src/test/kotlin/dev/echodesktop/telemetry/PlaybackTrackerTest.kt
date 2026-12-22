package dev.echodesktop.telemetry

import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.EngineState
import dev.echodesktop.core.playback.QueueItem
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackTrackerTest {
    private var now = 0L
    private val ended = ArrayList<PlaybackRecord>()
    private val events = ArrayList<String>()
    private val tracker = PlaybackTracker(
        nanos = { now * 1_000_000 }, clock = { now },
        onChange = { r, c -> if (c == PlaybackTracker.Change.Ended) ended += r },
        event = { name, _, props, _ -> events += if (name == "playback.state") "${props["from"]}>${props["to"]}" else name },
    )

    private fun item(id: String, ms: Long = 200_000) = QueueItem("src", Track(id = id, title = "Title $id", duration = ms))
    private val playing = EngineState(isPaused = false, isIdle = false)

    /** Plays [ms] with the position updates the engine sends. */
    private fun play(ms: Long, from: Long = 0) {
        var done = 0L
        while (done < ms) {
            val step = minOf(1_000, ms - done)
            now += step
            done += step
            tracker.engine(playing.copy(positionMs = from + done))
        }
    }

    private fun start(item: QueueItem, reason: String = "play") {
        tracker.requested(item, reason, 0, true, "ui")
        now += 300
        tracker.loading(item, item.track, EngineSource("https://example.com/a"), "stream", emptyMap())
        tracker.engine(playing.copy(isBuffering = true))
        now += 200
        tracker.engine(playing)
    }

    @Test
    fun `counts only the time really heard`() {
        val a = item("a")
        start(a)
        play(40_000)
        tracker.engine(playing.copy(isPaused = true, positionMs = 40_000))
        now += 20_000
        tracker.engine(playing.copy(isPaused = false, positionMs = 40_000))
        tracker.engine(playing.copy(isBuffering = true, positionMs = 40_000))
        now += 3_000
        tracker.engine(playing.copy(positionMs = 40_000))
        play(10_000, 40_000)
        tracker.requested(item("b"), "next", 0, true, "keyboard")
        val r = ended.single()
        assertEquals(50_000, r.listenedMs)
        assertEquals(20_000, r.pausedNanos / 1_000_000)
        assertEquals(3_000, r.stalledNanos / 1_000_000)
        assertEquals(500, r.firstSoundMs)
        assertEquals(300, r.resolveMs)
        assertEquals("skip_next", r.endReason)
        assertTrue(r.skipped && r.counted && !r.completed)
        assertEquals(1, r.pauses)
        assertEquals(1, r.stalls)
        assertEquals("keyboard", tracker.record?.origin)
    }

    @Test
    fun `a natural end is a completed listening and repeats are separate`() {
        val a = item("a", 60_000)
        start(a)
        play(60_000)
        tracker.ended()
        assertTrue(ended.single().completed)
        start(a, "auto")
        assertEquals(1, ended.size)
        tracker.stopped("app_closed")
        assertEquals(listOf("natural", "app_closed"), ended.map { it.endReason })
        assertFalse(ended[0].playbackId == ended[1].playbackId)
        assertEquals(ended[0].trackUid, ended[1].trackUid)
    }

    @Test
    fun `a retry stays the same playback`() {
        val a = item("a")
        tracker.requested(a, "play", 0, true, "ui")
        tracker.error(a, "resolve", "server down", null, "retry")
        val id = tracker.playbackId
        tracker.requested(a, "retry", 0, true, "ui")
        assertEquals(id, tracker.playbackId)
        assertEquals(1, tracker.record?.retries)
        assertTrue(ended.isEmpty())
    }

    @Test
    fun `the state of the previous file is not the one of the new track`() {
        start(item("a"))
        play(5_000)
        tracker.requested(item("b"), "next", 0, true, "ui")
        play(2_000) // the engine still plays the previous file
        assertEquals(0, tracker.record?.listenedMs)
        assertNull(tracker.record?.firstSoundMs)
    }

    @Test
    fun `sleeping while playing does not count as listening`() {
        start(item("a"))
        play(5_000)
        now += 3_600_000
        tracker.engine(playing.copy(positionMs = 5_000))
        assertEquals(5_000, tracker.record?.listenedMs)
    }

    @Test
    fun `short tracks count from the half`() {
        start(item("a", 20_000))
        play(12_000)
        tracker.stopped("cleared")
        assertTrue(ended.single().counted)
    }
}
