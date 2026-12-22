package dev.echodesktop.core.playback

import kotlin.math.abs

/**
 * Time removed by "skip silence" since the last seek. The player's clock counts what is played, so
 * without this the progress bar and the lyrics fall behind the song by the length of every silence.
 */
class SkippedSilence {
    @Volatile
    var skippedMs = 0L
        private set
    private var lastMs: Long? = null

    /** Called when the audio is reloaded or moved: the filters start counting again. */
    @Synchronized
    fun reset() {
        skippedMs = 0
        lastMs = null
    }

    /**
     * Takes the samples counted before and after the filter. The filter holds a silence back until it
     * knows whether to drop it: the difference only counts once it has stopped moving.
     */
    @Synchronized
    fun update(samplesIn: Long, samplesOut: Long, rateHz: Int) {
        if (rateHz <= 0) return
        val ms = ((samplesIn - samplesOut) * 1000 / rateHz).coerceAtLeast(0)
        val last = lastMs
        lastMs = ms
        if (last != null && abs(ms - last) <= STEADY_MS) skippedMs = ms
    }

    private companion object {
        const val STEADY_MS = 30L
    }
}
