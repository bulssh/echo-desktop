package dev.echodesktop.core.playback

import java.util.Locale
import kotlin.math.pow

/** Builds the libavfilter chain (mpv `af` property) for [AudioEffects]. Pure and testable. */
object AudioFilters {
    fun chain(effects: AudioEffects): String {
        val filters = mutableListOf<String>()
        if (effects.skipSilence) {
            filters += "lavfi=[silenceremove=start_periods=1:start_threshold=-50dB:stop_periods=-1:stop_duration=1:stop_threshold=-50dB]"
        }
        // Boosting bands pushes loud masters past full scale. Lowering the level by the whole boost
        // is clean but much quieter, so take back half of it here and let a slow limiter (below)
        // catch the remaining peaks: measured ~0.2 % distortion vs 5 % with the default fast one.
        val headroom = headroomDb(effects)
        if (headroom > 0.0) filters += "lavfi=[volume=${String.format(Locale.ROOT, "%.2f", -headroom)}dB]"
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
        if (bass > 0) filters += "lavfi=[bass=g=$bass:f=110:t=q:w=0.6]"
        // Slow attack/release: a 5 ms attack (the default) reshapes each bass wave and distorts it.
        if (filters.isNotEmpty() || bass > 0) filters += "lavfi=[alimiter=limit=0.95:attack=50:release=1000]"
        // Last in the chain: measures what is actually heard; read through "af-metadata/viz".
        if (effects.visualizer) filters += "@$VISUALIZER_LABEL:lavfi=[astats=metadata=1:reset=1]"
        return filters.joinToString(",")
    }

    /**
     * Attenuation in dB applied before the equalizers: half of the largest boost that the simple
     * equalizer, the bass boost and the parametric equalizer (its preamp included) give to any
     * frequency. 0 when nothing is boosted. The limiter handles the other half.
     */
    fun headroomDb(effects: AudioEffects): Double {
        val bands = buildList {
            if (effects.equalizerEnabled) {
                AudioEffects.EQ_BANDS_HZ.zip(effects.equalizerDb).forEach { (hz, db) ->
                    val gain = db.coerceIn(-AudioEffects.MAX_GAIN_DB, AudioEffects.MAX_GAIN_DB)
                    // FFmpeg "equalizer" with a one-octave width is a peak filter of Q ≈ 1.41.
                    if (gain != 0) add(EqBand(EqFilterType.Peak, hz.toDouble(), gain.toDouble(), ONE_OCTAVE_Q))
                }
            }
            val bass = effects.bassBoostDb.coerceIn(0, AudioEffects.MAX_GAIN_DB)
            if (bass > 0) add(EqBand(EqFilterType.LowShelf, BASS_HZ, bass.toDouble(), BASS_Q))
        }
        val eq = effects.parametric.sanitized()
        val parametric = if (eq.enabled) eq.bands.filter { it.enabled } else emptyList()
        val preamp = if (eq.enabled) eq.preampDb else 0.0
        if (bands.isEmpty() && parametric.isEmpty() && preamp <= 0.0) return 0.0
        val peak = (0..GRID_POINTS).maxOf { i ->
            val hz = 20.0 * 1000.0.pow(i / GRID_POINTS.toDouble())
            preamp + bands.sumOf { it.responseDb(hz) } + parametric.sumOf { it.responseDb(hz) }
        }
        return if (peak <= 0.0) 0.0 else peak * HEADROOM_SHARE
    }

    const val VISUALIZER_LABEL = "viz"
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
}
