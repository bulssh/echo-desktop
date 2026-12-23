package dev.echodesktop.core.playback

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AudioFiltersStretchTest {
    private fun chain(speed: Double, pitchWithSpeed: Boolean = false, fineStretch: Boolean = true) =
        AudioFilters.chain(AudioEffects(speed = speed, pitchWithSpeed = pitchWithSpeed), fineStretch = fineStretch)

    @Test
    fun `slowed playback with the pitch kept is stretched before the limiter`() {
        val filters = chain(0.7).split(",")
        assertEquals("rubberband=engine=finer", filters.first())
        assertTrue("alimiter" in filters.last(), filters.last())
    }

    @Test
    fun `every other speed setting leaves the sound chain empty`() {
        assertEquals("", chain(1.0))
        assertEquals("", chain(1.5))
        assertEquals("", chain(0.7, pitchWithSpeed = true))
        assertEquals("", chain(0.7, fineStretch = false))
    }
}
