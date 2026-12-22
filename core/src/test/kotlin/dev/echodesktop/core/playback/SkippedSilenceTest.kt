package dev.echodesktop.core.playback

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class SkippedSilenceTest {
    @Test
    fun `counts a removed silence once it is over, and starts again after a seek`() {
        val silence = SkippedSilence()
        silence.update(1_000, 1_000, 1_000)
        silence.update(1_900, 1_400, 1_000) // A silence is being held back: not known to be dropped yet.
        assertEquals(0, silence.skippedMs)
        silence.update(5_000, 2_000, 1_000)
        silence.update(5_200, 2_200, 1_000)
        assertEquals(3_000, silence.skippedMs)
        silence.reset()
        assertEquals(0, silence.skippedMs)
    }

    @Test
    fun `reads the sample count of a filter`() {
        assertEquals(441_460, AudioFilters.sampleCount("lavfi.astats.Overall.Number_of_samples=441460.000000"))
        assertEquals(441_460, AudioFilters.sampleCount("{\"lavfi.astats.Overall.Number_of_samples\":\"441460.000000\"}"))
        assertEquals(null, AudioFilters.sampleCount(""))
    }
}
