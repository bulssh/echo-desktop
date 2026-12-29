package dev.echodesktop.app.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.EqBand
import dev.echodesktop.core.playback.EqFilterType
import dev.echodesktop.core.playback.ParametricEq
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** What comes out for the loudspeakers, measured on pure sounds. */
class EffectsProcessorTest {
    private fun level(samples: List<Short>): Double = 20 * log10(sqrt(samples.drop(samples.size / 2).sumOf { it.toDouble() * it } / (samples.size / 2)))

    /** Change of level of a sound of [hz], in decibels, when [effects] are chosen while it plays. */
    private fun change(effects: AudioEffects, hz: Double, rate: Int = 48_000): Double {
        val processor = EffectsProcessor()
        processor.configure(AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        fun play(): List<Short> = (0 until 100).flatMap { block ->
            val frames = rate / 100
            val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
            repeat(frames) { i -> val v = (2000 * sin(2 * PI * hz * (block * frames + i) / rate)).toInt().toShort(); input.putShort(v); input.putShort(v) }
            input.flip()
            processor.queueInput(input)
            val out = processor.output.asShortBuffer()
            List(out.remaining()) { out.get(it) }
        }
        val before = level(play())
        processor.set(effects)
        return level(play()) - before
    }

    private fun flat() = AudioEffects.EQ_BANDS_HZ.map { 0 }
    private fun band(hz: Int, db: Int) = flat().toMutableList().also { it[AudioEffects.EQ_BANDS_HZ.indexOf(hz)] = db }

    @Test
    fun `a band changes its own sounds as soon as it is moved`() {
        val eq = AudioEffects(equalizerDb = band(1000, -12), equalizerEnabled = true)
        assertEquals(-12.0, change(eq, 1000.0), 0.5)
        assertEquals(-12.0, change(eq, 1000.0, rate = 44_100), 0.5)
        assertEquals(0.0, change(eq, 100.0), 0.5)
    }

    @Test
    fun `a boost is heard against the other sounds`() {
        val eq = AudioEffects(equalizerDb = band(62, 10), equalizerEnabled = true)
        assertEquals(10.0, change(eq, 62.0) - change(eq, 4000.0), 0.7)
    }

    @Test
    fun `bass boost and parametric equalizer`() {
        val bass = AudioEffects(bassBoostDb = 10)
        assertEquals(10.0, change(bass, 30.0) - change(bass, 4000.0), 1.5)
        val parametric = AudioEffects(parametric = ParametricEq(enabled = true, bands = listOf(EqBand(EqFilterType.Peak, 3000.0, -9.0, 1.4))))
        assertEquals(-9.0, change(parametric, 3000.0), 0.5)
    }

    @Test
    fun `nothing changes when everything is off`() = assertEquals(0.0, change(AudioEffects(equalizerDb = band(1000, -12)), 1000.0), 0.01)
}
