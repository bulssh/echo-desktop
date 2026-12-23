package dev.echodesktop.core.playback

import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

/** Sleep timer set to a time of day. */
object SleepClock {
    private val TIME = Regex("""(\d{1,2})\s*[:hH.]\s*(\d{2})""")

    /** Milliseconds from [now] to the next [text] ("23:30", "7h05"), or null when it is not a time. */
    fun delayUntil(text: String, now: LocalDateTime = LocalDateTime.now()): Long? {
        val (hour, minute) = TIME.matchEntire(text.trim())?.destructured ?: return null
        if (hour.toInt() > 23 || minute.toInt() > 59) return null
        val today = now.toLocalDate().atTime(LocalTime.of(hour.toInt(), minute.toInt()))
        return Duration.between(now, if (today.isAfter(now)) today else today.plusDays(1)).toMillis()
    }
}
