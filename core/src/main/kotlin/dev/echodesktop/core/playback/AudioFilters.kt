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
        val bass = effects.bassBoostDb.coerceIn(0, AudioEffects.MAX_GAIN_DB)
        if (bass > 0) filters += "lavfi=[bass=g=$bass:f=110:w=0.6]"
        if (filters.isNotEmpty() || bass > 0) filters += "lavfi=[alimiter=limit=0.95]"
        return filters.joinToString(",")
    }

    fun speed(effects: AudioEffects): String =
        String.format(Locale.ROOT, "%.3f", effects.speed.coerceIn(AudioEffects.MIN_SPEED, AudioEffects.MAX_SPEED))
}
