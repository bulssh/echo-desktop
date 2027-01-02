package dev.echodesktop.core.playback

import kotlinx.coroutines.flow.Flow

/** From [atMs] on, to compare with [EngineState.positionMs], the station gives adverts, or something else again. */
data class HeardAdverts(val atMs: Double, val areAdverts: Boolean)

/** Recognises adverts by their sound, for the stations that do not announce them. */
interface AdvertEar {
    /** Each change, starting from no advert. Ends with the connection to the station; at once when its sound cannot be read. */
    fun listen(source: EngineSource): Flow<HeardAdverts>
}
