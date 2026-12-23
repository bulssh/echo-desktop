package dev.echodesktop.core.playback

import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SleepClockTest {
    private val now = LocalDateTime.of(2026, 3, 10, 22, 30)

    @Test
    fun `a time later today or tomorrow`() {
        assertEquals(60 * 60_000L, SleepClock.delayUntil("23:30", now))
        assertEquals(60 * 60_000L, SleepClock.delayUntil(" 23h30 ", now))
        assertEquals(9 * 60 * 60_000L, SleepClock.delayUntil("7:30", now))
        assertEquals(24 * 60 * 60_000L, SleepClock.delayUntil("22:30", now))
    }

    @Test
    fun `anything else is refused`() {
        listOf("", "24:00", "12:60", "abc", "12", "99999999999:00", "12:3").forEach { assertNull(SleepClock.delayUntil(it, now), it) }
    }
}
