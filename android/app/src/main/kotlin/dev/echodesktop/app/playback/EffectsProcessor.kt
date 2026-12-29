package dev.echodesktop.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.AudioFilters
import dev.echodesktop.core.playback.EqBand
import dev.echodesktop.core.playback.EqFilterType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** Equalizers, bass boost and level of the sound, with the same filters as on the desktop. */
@OptIn(UnstableApi::class)
class EffectsProcessor : BaseAudioProcessor() {
    @Volatile private var wanted = AudioEffects()
    private var applied: AudioEffects? = null
    private var chain: EffectsChain? = null

    /** Level of the last piece of sound, 0 to 1; null when nobody looks at it. */
    @Volatile var level: Float? = null
        private set

    fun set(effects: AudioEffects) { wanted = effects }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        applied = null
        // Always in the chain: an effect that is turned on is heard at once.
        return inputAudioFormat
    }

    override fun onFlush() { applied = null }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val effects = wanted
        if (effects != applied) {
            chain = EffectsChain.of(effects, inputAudioFormat.sampleRate.toDouble(), inputAudioFormat.channelCount, chain)
            applied = effects
            if (!effects.visualizer) level = null
        }
        val out = replaceOutputBuffer(size)
        val filters = chain
        if (filters == null && !effects.visualizer) {
            out.put(inputBuffer)
        } else {
            val from = inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer()
            val samples = DoubleArray(from.remaining()) { from.get(it) / FULL_SCALE }
            filters?.process(samples)
            if (effects.visualizer) level = level(samples)
            for (v in samples) out.putShort((v * FULL_SCALE).coerceIn(-FULL_SCALE, FULL_SCALE - 1).toInt().toShort())
            inputBuffer.position(inputBuffer.limit())
        }
        out.flip()
    }

    private fun level(samples: DoubleArray): Float {
        val rms = sqrt(samples.sumOf { it * it } / samples.size)
        return if (rms <= 0) 0f else ((20 * log10(rms) + FLOOR_DB) / FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
    }

    private companion object {
        const val FULL_SCALE = 32768.0
        const val FLOOR_DB = 60.0
    }
}

/** The filters of one setting, for [channels] interleaved channels. */
internal class EffectsChain private constructor(
    private val channels: Int, private val filters: List<Biquad>, private val gain: Double, private val bass: AdaptiveBass?, private val limiter: Limiter,
) {
    fun process(samples: DoubleArray) {
        for (filter in filters) filter.run(samples)
        bass?.run(samples)
        if (gain != 1.0) for (i in samples.indices) samples[i] *= gain
        limiter.run(samples, channels)
    }

    companion object {
        /** Half of what goes past full scale is taken back beforehand, the rest is left to the limiter (see AudioFilters). */
        private const val HEADROOM_SHARE = 0.5

        /** Null when [effects] leave the sound as it is. [previous] hands its level over, so that a setting that changes makes no jump. */
        fun of(effects: AudioEffects, rate: Double, channels: Int, previous: EffectsChain? = null): EffectsChain? {
            val parametric = effects.parametric.sanitized().takeIf { it.enabled }
            val bands = AudioFilters.equalizerBands(effects) + parametric?.bands.orEmpty().filter { it.enabled && (!it.type.hasGain || it.gainDb != 0.0) }
            val shelf = AudioFilters.bassShelf(effects)
            val preamp = parametric?.preampDb ?: 0.0
            if (bands.isEmpty() && shelf == null && preamp == 0.0) return null
            val adaptive = if (effects.adaptiveBass && shelf != null) AdaptiveBass(shelf, rate, channels) else null
            val filters = bands + listOfNotNull(shelf.takeIf { adaptive == null })
            val limiter = previous?.limiter ?: Limiter(rate)
            val gainDb = preamp - AudioFilters.peakBoostDb(effects) * HEADROOM_SHARE
            // A filter below half the sampling rate only: the others cannot be heard anyway.
            return EffectsChain(channels, filters.filter { it.frequencyHz < rate / 2 }.map { Biquad(it, rate, channels) }, 10.0.pow(gainDb / 20), adaptive, limiter)
        }
    }
}

internal class Biquad(band: EqBand, rate: Double, private val channels: Int) {
    private val c = band.biquad(rate)
    private val z1 = DoubleArray(channels)
    private val z2 = DoubleArray(channels)

    fun run(samples: DoubleArray) {
        for (i in samples.indices) {
            val ch = i % channels
            val x = samples[i]
            val y = c[0] * x + z1[ch]
            z1[ch] = c[1] * x - c[3] * y + z2[ch]
            z2[ch] = c[2] * x - c[4] * y
            samples[i] = y
        }
    }
}

/** Boosts what is below 200 Hz, less when it is already loud: slow enough to follow the track and not each beat. */
internal class AdaptiveBass(shelf: EqBand, private val rate: Double, private val channels: Int) {
    private fun split(type: EqFilterType) = List(2) { Biquad(EqBand(type, SPLIT_HZ, 0.0, BUTTERWORTH_Q), rate, channels) }
    private val low = split(EqFilterType.LowPass)
    private val high = split(EqFilterType.HighPass)
    private val boost = Biquad(shelf, rate, channels)
    private val attack = exp(-1 / (ATTACK_S * rate))
    private val release = exp(-1 / (RELEASE_S * rate))
    private var power = 0.0

    fun run(samples: DoubleArray) {
        val lows = samples.copyOf()
        low.forEach { it.run(lows) }
        high.forEach { it.run(samples) }
        boost.run(lows)
        for (frame in 0 until samples.size / channels) {
            val at = frame * channels
            var now = 0.0
            for (ch in 0 until channels) now += lows[at + ch] * lows[at + ch]
            now /= channels
            val k = if (now > power) attack else release
            power = now + (power - now) * k
            // Above the knee, each decibel only counts for a third.
            val over = 10 * log10(power.coerceAtLeast(1e-12)) + KNEE_DB
            val gain = if (over <= 0) 1.0 else 10.0.pow(-over * (1 - 1 / RATIO) / 20)
            for (ch in 0 until channels) samples[at + ch] += lows[at + ch] * gain
        }
    }

    private companion object {
        const val SPLIT_HZ = 200.0
        const val BUTTERWORTH_Q = 0.7071
        const val ATTACK_S = 0.3
        const val RELEASE_S = 3.0
        const val RATIO = 3.0
        const val KNEE_DB = 12.0
    }
}

/** Keeps the peaks below full scale: at once, then lets go slowly, so that no wave is reshaped. */
internal class Limiter(rate: Double) {
    private val release = 1 - exp(-1 / rate)
    private var gain = 1.0

    fun run(samples: DoubleArray, channels: Int) {
        for (frame in 0 until samples.size / channels) {
            val at = frame * channels
            var peak = 0.0
            for (ch in 0 until channels) peak = maxOf(peak, abs(samples[at + ch]))
            gain += (1 - gain) * release
            if (peak * gain > LIMIT) gain = LIMIT / peak
            for (ch in 0 until channels) samples[at + ch] *= gain
        }
    }

    private companion object {
        const val LIMIT = 0.95
    }
}
