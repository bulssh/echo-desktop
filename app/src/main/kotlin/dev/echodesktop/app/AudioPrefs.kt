package dev.echodesktop.app

import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.AudioEngine
import dev.echodesktop.core.playback.TrackAudio
import dev.echodesktop.core.playback.TrackAudioStore
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Volume and audio effects, persisted in the application settings and applied to the engine. */
class AudioPrefs(private val store: KeyValueStore, private val engine: AudioEngine?, private val tracks: TrackAudioStore) {
    private val _volume = MutableStateFlow((store.getInt(KEY_VOLUME) ?: 100).coerceIn(0, 100))
    val volume: StateFlow<Int> = _volume.asStateFlow()
    private val _effects = MutableStateFlow(load())
    val effects: StateFlow<AudioEffects> = _effects.asStateFlow()

    /** Extension and identifier of the track being played. */
    @Volatile private var playing: Pair<String, String>? = null

    /** What the engine gets: the general effects, with those of the track being played on top. */
    val heard: AudioEffects
        get() = playing?.let { (extensionId, id) -> tracks[extensionId, id] }?.over(_effects.value) ?: _effects.value

    /** Plays beside the main one for a moment, as loud as it. */
    @Volatile private var companion: AudioEngine? = null

    fun accompany(engine: AudioEngine) {
        companion = engine
        engine.setVolume(_volume.value)
        engine.setEffects(_effects.value)
    }

    fun apply() {
        engine?.setVolume(_volume.value)
        engine?.setEffects(heard)
    }

    /** Told at each change of track. */
    fun follow(extensionId: String, trackId: String) {
        val before = heard
        playing = extensionId to trackId
        if (heard != before) engine?.setEffects(heard)
    }

    fun forTrack(extensionId: String, trackId: String): TrackAudio? = tracks[extensionId, trackId]

    /** Gives a track its own speed, pitch and bass; null goes back to the general ones. */
    fun setForTrack(extensionId: String, trackId: String, audio: TrackAudio?) {
        tracks[extensionId, trackId] = audio
        if (playing == extensionId to trackId) engine?.setEffects(heard)
    }

    fun setVolume(percent: Int) {
        val v = percent.coerceIn(0, 100)
        _volume.value = v
        store.putInt(KEY_VOLUME, v)
        engine?.setVolume(v)
        companion?.setVolume(v)
    }

    fun setEffects(effects: AudioEffects) {
        val e = sanitize(effects)
        _effects.value = e
        store.putString(KEY_SPEED, e.speed.toString())
        store.putBoolean(KEY_PITCH, e.pitchWithSpeed)
        store.putBoolean(KEY_SKIP_SILENCE, e.skipSilence)
        store.putInt(KEY_BASS, e.bassBoostDb)
        store.putBoolean(KEY_ADAPTIVE_BASS, e.adaptiveBass)
        store.putBoolean(KEY_EQ_ENABLED, e.equalizerEnabled)
        store.putString(KEY_EQ, e.equalizerDb.joinToString(","))
        store.putBoolean(KEY_PEQ_ENABLED, e.parametric.enabled)
        store.putString(KEY_PEQ, e.parametric.encode())
        if (!Look.material3) store.putBoolean(KEY_VISUALIZER, e.visualizer)
        engine?.setEffects(heard)
    }

    private fun load(): AudioEffects {
        val bands = store.getString(KEY_EQ)?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.size == AudioEffects.EQ_BANDS_HZ.size }
        return sanitize(
            AudioEffects(
                speed = store.getString(KEY_SPEED)?.toDoubleOrNull() ?: 1.0,
                pitchWithSpeed = store.getBoolean(KEY_PITCH) ?: false,
                skipSilence = store.getBoolean(KEY_SKIP_SILENCE) ?: false,
                bassBoostDb = store.getInt(KEY_BASS) ?: 0,
                adaptiveBass = store.getBoolean(KEY_ADAPTIVE_BASS) ?: false,
                equalizerDb = bands ?: List(AudioEffects.EQ_BANDS_HZ.size) { 0 },
                equalizerEnabled = store.getBoolean(KEY_EQ_ENABLED) ?: false,
                parametric = dev.echodesktop.core.playback.ParametricEq.decode(store.getString(KEY_PEQ), store.getBoolean(KEY_PEQ_ENABLED) ?: false),
                // The Material 3 look has no waveform: its choice is kept for the other look, and the sound is not measured.
                visualizer = !Look.material3 && store.getBoolean(KEY_VISUALIZER) == true,
            ),
        )
    }

    companion object {
        const val KEY_VOLUME = "volume"
        const val KEY_SPEED = "playback_speed"
        const val KEY_PITCH = "playback_pitch_follows_speed"
        const val KEY_SKIP_SILENCE = "skip_silence"
        const val KEY_BASS = "bass_boost"
        const val KEY_ADAPTIVE_BASS = "bass_boost_adaptive"
        const val KEY_EQ = "equalizer_bands"
        const val KEY_EQ_ENABLED = "equalizer_enabled"
        const val KEY_PEQ = "parametric_eq"
        const val KEY_PEQ_ENABLED = "parametric_eq_enabled"
        const val KEY_VISUALIZER = "waveform_visualizer"

        fun sanitize(e: AudioEffects): AudioEffects = e.copy(
            speed = e.speed.takeIf { it.isFinite() }?.coerceIn(AudioEffects.MIN_SPEED, AudioEffects.MAX_SPEED) ?: 1.0,
            bassBoostDb = e.bassBoostDb.coerceIn(0, AudioEffects.MAX_GAIN_DB),
            equalizerDb = e.equalizerDb.map { it.coerceIn(-AudioEffects.MAX_GAIN_DB, AudioEffects.MAX_GAIN_DB) },
            parametric = e.parametric.sanitized(),
        )
    }
}
