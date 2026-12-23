package dev.echodesktop.core.playback

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParametricEqTest {
    @Test
    fun `a peak band reaches its gain at its frequency and leaves far frequencies alone`() {
        val band = EqBand(EqFilterType.Peak, 1000.0, 6.0, 1.0)
        assertTrue(abs(band.responseDb(1000.0) - 6.0) < 0.05)
        assertTrue(abs(band.responseDb(50.0)) < 0.3)
    }

    @Test
    fun `a high pass cuts low frequencies`() {
        val band = EqBand(EqFilterType.HighPass, 200.0, 0.0, 0.707)
        assertTrue(band.responseDb(30.0) < -20)
        assertTrue(abs(band.responseDb(5000.0)) < 0.2)
    }

    @Test
    fun `settings text round-trips and hostile values are clamped`() {
        val eq = ParametricEq(true, -3.5, listOf(EqBand(EqFilterType.Notch, 60.0, 0.0, 8.0, false), EqBand(EqFilterType.Peak, 1e9, 99.0, -1.0)))
        val back = ParametricEq.decode(eq.encode(), true)
        assertEquals(EqFilterType.Notch, back.bands[0].type)
        assertEquals(false, back.bands[0].enabled)
        assertEquals(EqBand.MAX_HZ, back.bands[1].frequencyHz)
        assertEquals(EqBand.MAX_GAIN, back.bands[1].gainDb)
        assertEquals(EqBand.MIN_Q, back.bands[1].q)
        assertEquals(ParametricEq(true), ParametricEq.decode("garbage|x,y", true))
    }

    @Test
    fun `the filter chain contains the active bands and the preamp`() {
        val chain = AudioFilters.chain(AudioEffects(parametric = ParametricEq(true, -2.0, listOf(EqBand(EqFilterType.LowShelf, 100.0, 4.0, 0.7)))))
        assertTrue("volume=-2.00dB" in chain, chain)
        assertTrue("lowshelf=f=100:t=q:w=0.7:g=4" in chain, chain)
    }

    @Test
    fun `quality caps choose the best stream at or below the cap`() {
        val q = listOf(1411, 320, 256, 128)
        assertEquals(320, StreamSelection.select(q, QualityPreference.Kbps320) { it })
        assertEquals(128, StreamSelection.select(q, QualityPreference.Kbps192) { it })
        assertEquals(128, StreamSelection.select(q, QualityPreference.Kbps96) { it })
        assertEquals(1411, StreamSelection.select(q, QualityPreference.Highest) { it })
    }

    @Test
    fun `AutoEQ parametric files are read and written`() {
        val text = """
            Preamp: -6.2 dB
            Filter 1: ON LSC Fc 105 Hz Gain 2.8 dB Q 0.70
            Filter 2: ON PK Fc 1230 Hz Gain -3.1 dB Q 1.41
            Filter 3: OFF HSC Fc 10000 Hz Gain 1.5 dB Q 0.70
            Filter 4: ON XX Fc 10 Hz
        """.trimIndent()
        val eq = ParametricEq.parseApo(text)
        assertEquals(-6.2, eq.preampDb)
        assertEquals(3, eq.bands.size)
        assertEquals(EqBand(EqFilterType.Peak, 1230.0, -3.1, 1.41), eq.bands[1])
        assertEquals(false, eq.bands[2].enabled)
        assertEquals(eq, ParametricEq.parseApo(eq.toApo()))
    }

    @Test
    fun `visualizer measures the output last and parses astats levels`() {
        val chain = AudioFilters.chain(AudioEffects(visualizer = true, bassBoostDb = 3))
        assertTrue(chain.endsWith("@viz:lavfi=[astats=metadata=1:reset=1]"), chain)
        assertEquals(0.5f, AudioFilters.levelFromAstats("lavfi.astats.Overall.RMS_level=-30.000000,lavfi.astats.1.RMS_level=-29"))
        assertEquals(0f, AudioFilters.levelFromAstats("{\"lavfi.astats.Overall.RMS_level\": \"-inf\"}"))
        assertEquals(1f, AudioFilters.levelFromAstats("lavfi.astats.Overall.RMS_level=3.2"))
        assertEquals(null, AudioFilters.levelFromAstats(""))
    }

    @Test
    fun `the peak boost sums overlapping bands and ignores cuts`() {
        assertEquals(0.0, AudioFilters.peakBoostDb(AudioEffects()))
        assertEquals(0.0, AudioFilters.peakBoostDb(AudioEffects(equalizerEnabled = true, equalizerDb = List(10) { -6 })))
        val bass = AudioFilters.peakBoostDb(AudioEffects(bassBoostDb = 12))
        assertTrue(bass in 11.5..13.0, "$bass")
        // Neighbouring one-octave bands overlap: the summed peak is above the largest slider.
        val eq = AudioEffects(equalizerEnabled = true, equalizerDb = listOf(12, 12, 0, 0, 0, 0, 0, 0, 0, 0))
        assertTrue(AudioFilters.peakBoostDb(eq) > 13.0, "${AudioFilters.peakBoostDb(eq)}")
    }

    @Test
    fun `a bass boost at a normal volume keeps the rest of the music as loud`() {
        val boost = AudioEffects(bassBoostDb = 15)
        // Volume 20 % = -42 dB after the chain: the limiter only scales its own threshold.
        val quiet = AudioFilters.limiterLevels(boost, 0.2 * 0.2 * 0.2)
        assertEquals(1.0, quiet.levelIn * quiet.levelOut, 1e-9)
        assertEquals(64.0, quiet.levelOut, 1e-9)
        // Full volume: no room left, so half of the boost is taken back before the limiter.
        val loud = AudioFilters.limiterLevels(boost, 1.0)
        assertEquals(1.0, loud.levelOut, 1e-9)
        assertTrue(20 * kotlin.math.log10(loud.levelIn) in -8.5..-7.0, "${loud.levelIn}")
        // Volume 70 % (-9.3 dB) leaves part of the room: less is taken back.
        val mid = AudioFilters.limiterLevels(boost, 0.7 * 0.7 * 0.7)
        assertTrue(mid.levelIn * mid.levelOut in loud.levelIn..0.999, "$mid")
        // Nothing boosted: no attenuation at all.
        val flat = AudioFilters.limiterLevels(AudioEffects(skipSilence = true), 1.0)
        assertEquals(AudioFilters.LimiterLevels(1.0, 1.0), flat)
    }

    @Test
    fun `boosted chains run in float and end with the labelled slow limiter`() {
        val chain = AudioFilters.chain(AudioEffects(bassBoostDb = 12), 0.008)
        assertTrue(chain.startsWith("lavfi=[aformat=sample_fmts=flt|fltp]"), chain)
        assertTrue("volume=" !in chain, chain)
        assertTrue("@lim:lavfi=[alimiter=level_in=0.015625:level_out=64.000000:limit=0.95:attack=50:release=1000:level=0]" in chain, chain)
        assertEquals("", AudioFilters.chain(AudioEffects()))
    }

    @Test
    fun `the adaptive bass is off by default and leaves the fixed boost unchanged`() {
        assertEquals(false, AudioEffects().adaptiveBass)
        val fixed = AudioFilters.chain(AudioEffects(bassBoostDb = 15), 0.008)
        assertTrue("lavfi=[bass=g=15:f=110:t=q:w=0.6]" in fixed && "acrossover" !in fixed, fixed)
        val adaptive = AudioFilters.chain(AudioEffects(bassBoostDb = 15, adaptiveBass = true), 0.008)
        assertTrue("lavfi=[acrossover=split=200:order=4th[lo][hi];[lo]bass=g=15:" in adaptive, adaptive)
        assertTrue("acompressor=threshold=1:ratio=3:attack=300:release=3000" in adaptive, adaptive)
        // Same limiter levels: the compressor only lowers what the fixed boost would give.
        assertEquals(fixed.substringAfter("@lim:"), adaptive.substringAfter("@lim:"))
        assertEquals("", AudioFilters.chain(AudioEffects(adaptiveBass = true)))
    }
}
