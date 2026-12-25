package dev.echodesktop.app.ui.components

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class BeatTest {
    @Test
    fun `animations that ask at different moments wake up together`() {
        for (now in listOf(-70L, 0L, 1_000L, 12_345L)) {
            val beat = now + untilBeat(now, 33)
            for (later in now until beat) assertEquals(beat, later + untilBeat(later, 33))
            // A slower animation wakes up on a beat of the others.
            assertEquals(0, (now + untilBeat(now, 99)) % 33)
        }
    }
}
