package dev.echodesktop.core.playback

import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

/** Builds the libavfilter chain (mpv `af` property) for [AudioEffects]. Pure and testable. */
object AudioFilters {
    /**
     * [outputGain] is the linear gain the player applies after this chain (mpv's volume, cubic:
     * (percent / 100)³), or 1.0 when that gain is not applied to float samples. [fineStretch] is false when
     * the player has no Rubber Band filter (see [stretches]).
     */
    fun chain(effects: AudioEffects, outputGain: Double = 1.0, fineStretch: Boolean = true): String {
        val filters = mutableListOf<String>()
        if (effects.skipSilence) {
            // Counted before and after: the player's clock ignores what is removed (see [SkippedSilence]).
            filters += "@$SILENCE_IN_LABEL:lavfi=[$SAMPLE_COUNT]"
            filters += "lavfi=[silenceremove=start_periods=1:start_threshold=-50dB:stop_periods=-1:stop_duration=1:stop_threshold=-50dB]"
            filters += "@$SILENCE_OUT_LABEL:lavfi=[$SAMPLE_COUNT]"
        }
        // Float from here on: boosted samples may go past 1.0 until the limiter, and FFmpeg's
        // equalizers would clip them in a 16-bit format.
        if (peakBoostDb(effects) > 0.0) filters += "lavfi=[aformat=sample_fmts=flt|fltp]"
        if (effects.equalizerEnabled) {
            AudioEffects.EQ_BANDS_HZ.zip(effects.equalizerDb).forEach { (hz, db) ->
                val gain = db.coerceIn(-AudioEffects.MAX_GAIN_DB, AudioEffects.MAX_GAIN_DB)
                if (gain != 0) filters += "lavfi=[equalizer=f=$hz:width_type=o:w=1:g=$gain]"
            }
        }
        val eq = effects.parametric.sanitized()
        if (eq.enabled) {
            if (eq.preampDb != 0.0) filters += "lavfi=[volume=${String.format(Locale.ROOT, "%.2f", eq.preampDb)}dB]"
            eq.bands.filter { it.enabled && (!it.type.hasGain || it.gainDb != 0.0) }.forEach { filters += "lavfi=[${it.ffmpeg()}]" }
        }
        val bass = effects.bassBoostDb.coerceIn(0, AudioEffects.MAX_GAIN_DB)
        if (bass > 0) filters += if (effects.adaptiveBass) "lavfi=[${adaptiveBass(bass)}]" else "lavfi=[bass=g=$bass:f=110:t=q:w=0.6]"
        // Before the limiter: rebuilt waves can peak a little higher than the original ones.
        if (fineStretch && stretches(effects)) filters += STRETCH
        // Slow attack/release: a 5 ms attack (the default) reshapes each bass wave and distorts it.
        // The limiter watches the level after the player's volume (see [limiterLevels]): at a
        // normal listening volume a boost fits below full scale and nothing gets quieter.
        if (filters.isNotEmpty()) {
            val (levelIn, levelOut) = limiterLevels(effects, outputGain)
            filters += "@$LIMITER_LABEL:lavfi=[alimiter=level_in=${num(levelIn)}:level_out=${num(levelOut)}" +
                ":limit=0.95:attack=50:release=1000:level=0]"
        }
        // Last in the chain: measures what is actually heard; read through "af-metadata/viz".
        if (effects.visualizer) filters += "@$VISUALIZER_LABEL:lavfi=[astats=metadata=1:reset=1]"
        return filters.joinToString(",")
    }

    /**
     * True when the sound is slowed down with its pitch kept. mpv's own filter (scaletempo2) then
     * repeats 12 ms pieces, heard as a rough, choppy sound. Rubber Band's fine engine rebuilds
     * the sound instead. mpv hands its speed to the first filter of the chain that accepts it, so
     * scaletempo2 stays idle. It costs more CPU, hence only for this case: faster than normal,
     * pieces are dropped, not repeated.
     */
    fun stretches(effects: AudioEffects): Boolean = !effects.pitchWithSpeed && speed(effects).toDouble() < 1.0

    /**
     * Same shelf, but only on the band below 200 Hz, followed by a slow compressor (attack 0.3 s,
     * release 3 s, so it follows the track, not each beat): bass that is already loud gets less of
     * the boost. Measured at +15 dB on test signals: +12 dB on a bass-light mix, +9 dB on a
     * medium one, +6 dB on a bass-heavy one; mids and treble untouched. Small boosts stay whole.
     */
    internal fun adaptiveBass(gainDb: Int): String =
        "acrossover=split=200:order=4th[lo][hi];" +
            "[lo]bass=g=$gainDb:f=110:t=q:w=0.6,acompressor=threshold=1:ratio=3:attack=300:release=3000:knee=4:detection=rms[l];" +
            "[l][hi]amix=inputs=2:normalize=0"

    /** Input and output levels of the limiter, changed live with mpv's `af-command`. */
    data class LimiterLevels(val levelIn: Double, val levelOut: Double)

    /**
     * The player's volume comes after this chain, so at volume 20 (-42 dB) a +15 dB bass boost
     * still ends far below full scale. The limiter's input is scaled down by that volume (up to
     * 36 dB, the filter's range) and its output scaled back up, so it only acts on what would
     * really clip. When the volume leaves less room than the boost, half of the missing part is
     * taken back before the limiter (measured clean, ~0.2 % distortion) and the rest is limited.
     */
    fun limiterLevels(effects: AudioEffects, outputGain: Double): LimiterLevels {
        val gain = if (outputGain.isFinite()) outputGain.coerceIn(0.0, 1.0) else 1.0
        val roomDb = if (gain <= 0.0) MAX_ROOM_DB else (-20 * log10(gain)).coerceIn(0.0, MAX_ROOM_DB)
        val preGainDb = (peakBoostDb(effects) - roomDb).coerceAtLeast(0.0) * HEADROOM_SHARE
        val room = 10.0.pow(-roomDb / 20)
        return LimiterLevels((room * 10.0.pow(-preGainDb / 20)).coerceIn(MIN_LEVEL, 1.0), 1 / room)
    }

    /**
     * Largest boost in dB that the simple equalizer, the bass boost and the parametric equalizer
     * (its preamp included) give to any frequency; 0 when nothing is boosted.
     */
    fun peakBoostDb(effects: AudioEffects): Double {
        val bands = equalizerBands(effects) + listOfNotNull(bassShelf(effects))
        val eq = effects.parametric.sanitized()
        val parametric = if (eq.enabled) eq.bands.filter { it.enabled } else emptyList()
        val preamp = if (eq.enabled) eq.preampDb else 0.0
        if (bands.isEmpty() && parametric.isEmpty() && preamp <= 0.0) return 0.0
        val peak = (0..GRID_POINTS).maxOf { i ->
            val hz = 20.0 * 1000.0.pow(i / GRID_POINTS.toDouble())
            preamp + bands.sumOf { it.responseDb(hz) } + parametric.sumOf { it.responseDb(hz) }
        }
        return peak.coerceAtLeast(0.0)
    }

    /** The simple equalizer as filters. */
    fun equalizerBands(effects: AudioEffects): List<EqBand> = if (!effects.equalizerEnabled) emptyList() else {
        AudioEffects.EQ_BANDS_HZ.zip(effects.equalizerDb).mapNotNull { (hz, db) ->
            val gain = db.coerceIn(-AudioEffects.MAX_GAIN_DB, AudioEffects.MAX_GAIN_DB)
            // FFmpeg "equalizer" with a one-octave width is a peak filter of Q ≈ 1.41.
            if (gain == 0) null else EqBand(EqFilterType.Peak, hz.toDouble(), gain.toDouble(), ONE_OCTAVE_Q)
        }
    }

    /** The bass boost as a filter; null when it is off. */
    fun bassShelf(effects: AudioEffects): EqBand? = effects.bassBoostDb.coerceIn(0, AudioEffects.MAX_GAIN_DB)
        .takeIf { it > 0 }?.let { EqBand(EqFilterType.LowShelf, BASS_HZ, it.toDouble(), BASS_Q) }

    private const val STRETCH = "rubberband=engine=finer"
    const val VISUALIZER_LABEL = "viz"
    const val LIMITER_LABEL = "lim"
    const val SILENCE_IN_LABEL = "silin"
    const val SILENCE_OUT_LABEL = "silout"
    private const val SAMPLE_COUNT = "astats=metadata=1:reset=0:measure_perchannel=none:measure_overall=Number_of_samples"
    private val samples = Regex("""Overall\.Number_of_samples[=:"\s]*(\d+)""")

    /** Samples counted so far by one of the silence labels, from its "af-metadata". */
    fun sampleCount(metadata: String): Long? = samples.find(metadata)?.groupValues?.get(1)?.toLongOrNull()

    private val MAX_ROOM_DB = -20 * log10(MIN_LEVEL) // 36.1 dB, the range of alimiter levels
    private const val MIN_LEVEL = 0.015625
    private const val ONE_OCTAVE_Q = 1.414
    private const val BASS_HZ = 110.0
    private const val BASS_Q = 0.6
    private const val GRID_POINTS = 240
    private const val HEADROOM_SHARE = 0.5
    private const val FLOOR_DB = 60f
    private val rms = Regex("""Overall\.RMS_level[=:"\s]*(-?inf|-?\d+(?:\.\d+)?)""")
    private val peak = Regex("""Overall\.Peak_level[=:"\s]*(-?inf|-?\d+(?:\.\d+)?)""")

    /**
     * Level 0..1 from the astats metadata of the last frame (mpv "af-metadata"): the overall RMS
     * in dBFS, mapped linearly from -60 dB (silence) to 0 dB (full scale).
     */
    fun levelFromAstats(metadata: String): Float? {
        // RMS of each frame follows the beat; per-frame peaks sit near 0 dB on loud masters.
        val value = (rms.find(metadata) ?: peak.find(metadata))?.groupValues?.get(1) ?: return null
        val db = value.toFloatOrNull() ?: return 0f
        return ((db + FLOOR_DB) / FLOOR_DB).coerceIn(0f, 1f)
    }

    fun speed(effects: AudioEffects): String =
        String.format(Locale.ROOT, "%.3f", effects.speed.coerceIn(AudioEffects.MIN_SPEED, AudioEffects.MAX_SPEED))

    private fun num(v: Double) = String.format(Locale.ROOT, "%.6f", v)
}
