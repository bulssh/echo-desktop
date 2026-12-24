package dev.echodesktop.core.playback

import dev.echodesktop.core.settings.KeyValueStore
import java.security.MessageDigest

/** Speed, pitch and bass of one track, used instead of the general ones. */
data class TrackAudio(val speed: Double, val pitchWithSpeed: Boolean, val bassBoostDb: Int) {
    constructor(effects: AudioEffects) : this(effects.speed, effects.pitchWithSpeed, effects.bassBoostDb)

    fun over(general: AudioEffects) = general.copy(speed = speed, pitchWithSpeed = pitchWithSpeed, bassBoostDb = bassBoostDb)

    internal fun encode() = "$speed;$pitchWithSpeed;$bassBoostDb"

    internal companion object {
        fun decode(text: String): TrackAudio? {
            val parts = text.split(';').takeIf { it.size == 3 } ?: return null
            return TrackAudio(
                speed = parts[0].toDoubleOrNull()?.takeIf { it in AudioEffects.MIN_SPEED..AudioEffects.MAX_SPEED } ?: return null,
                pitchWithSpeed = parts[1].toBooleanStrictOrNull() ?: return null,
                bassBoostDb = parts[2].toIntOrNull()?.takeIf { it in 0..AudioEffects.MAX_GAIN_DB } ?: return null,
            )
        }
    }
}

/** Remembers the [TrackAudio] of the tracks that have one. */
class TrackAudioStore(private val store: KeyValueStore) {
    operator fun get(extensionId: String, trackId: String): TrackAudio? = store.getString(key(extensionId, trackId))?.let(TrackAudio::decode)

    /** Null goes back to the general settings. */
    operator fun set(extensionId: String, trackId: String, audio: TrackAudio?) = store.putString(key(extensionId, trackId), audio?.encode())

    // A digest: identifiers can be long (paths, links) and do not need to be readable on disk.
    private fun key(extensionId: String, trackId: String): String =
        MessageDigest.getInstance("SHA-256").digest("$extensionId\n$trackId".toByteArray()).joinToString("") { "%02x".format(it) }
}
