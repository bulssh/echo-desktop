package dev.echodesktop.core.playback

import java.util.Locale

/** Builds the libavfilter chain (mpv `af` property) for [AudioEffects]. Pure and testable. */
object AudioFilters {
    fun chain(effects: AudioEffects): String {
        val filters = mutableListOf<String>()
        if (effects.skipSilence) {
            filters += "lavfi=[silenceremove=start_periods=1:start_threshold=-50dB:stop_periods=-1:stop_duration=1:stop_threshold=-50dB]"
        }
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
        if (bass > 0) filters += "lavfi=[bass=g=$bass:f=110:w=0.6]"
        if (filters.isNotEmpty() || bass > 0) filters += "lavfi=[alimiter=limit=0.95]"
        // Last in the chain: measures what is actually heard; read through "af-metadata/viz".
        if (effects.visualizer) filters += "@$VISUALIZER_LABEL:lavfi=[astats=metadata=1:reset=1]"
        return filters.joinToString(",")
    }

    const val VISUALIZER_LABEL = "viz"
    private const val FLOOR_DB = 60f
    private val rms = Regex("""Overall\.RMS_level[=:"\s]*(-?inf|-?\d+(?:\.\d+)?)""")
    private val peak = Regex("""Overall\.Peak_level[=:"\s]*(-?inf|-?\d+(?:\.\d+)?)""")

    /**
     * Level 0..1 from the astats metadata of the last frame (mpv "af-metadata"): the overall RMS
     * in dBFS, mapped linearly from -60 dB (silence) to 0 dB (full scale).
     */
    fun levelFromAstats(metadata: String): Float? {
        // Peak follows drums and attacks, so the waveform moves even on loud, compressed masters.
        val value = (peak.find(metadata) ?: rms.find(metadata))?.groupValues?.get(1) ?: return null
        val db = value.toFloatOrNull() ?: return 0f
        return ((db + FLOOR_DB) / FLOOR_DB).coerceIn(0f, 1f)
    }

    fun speed(effects: AudioEffects): String =
        String.format(Locale.ROOT, "%.3f", effects.speed.coerceIn(AudioEffects.MIN_SPEED, AudioEffects.MAX_SPEED))
}
