package dev.echodesktop.core.playback

import kotlinx.coroutines.flow.Flow

/** A moment of the sound of a station: one channel at [LiveSound.RATE] samples per second, between -1 and 1. */
class LivePiece(
    /** Names the connection to the station: a new one starts again from zero. */
    val connection: Long,
    /** When the first sample is heard, to compare with [EngineState.positionMs]. */
    val atMs: Double,
    val samples: FloatArray,
) {
    val endMs: Double get() = atMs + samples.size * 1000.0 / LiveSound.RATE
}

/**
 * The sound of the station that plays, as it is received: a few seconds before it is heard. Nothing is downloaded twice
 * and nothing is decoded while nobody listens. All listeners share one decoder; one that is too slow misses pieces,
 * which shows in [LivePiece.atMs], and never holds back the player nor the others.
 */
interface LiveSound {
    /** Ends with the connection to the station; at once when its sound cannot be read. [source] is what the player was given. */
    fun listen(source: EngineSource): Flow<LivePiece>

    companion object { const val RATE = 16_000 }
}
