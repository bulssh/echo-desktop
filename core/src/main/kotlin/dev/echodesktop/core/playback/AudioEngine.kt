package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Streamable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** What the engine should open. Progressive and raw sources are served by the local stream proxy. */
data class EngineSource(
    val url: String,
    /** HTTP headers, only for adaptive streams (HLS/DASH) that cannot go through the proxy. */
    val headers: Map<String, String> = emptyMap(),
    /** Extra audio-only streams merged with [url] (separate audio/video sources). */
    val externalAudio: List<String> = emptyList(),
    val subtitles: List<String> = emptyList(),
    /** Badge shown next to the title: "FLAC", "320 kbps", "Local"… (display only). */
    val label: String? = null,
    val isVideo: Boolean = false,
    /** A live stream (radio): no fixed duration, no seeking. */
    val isLive: Boolean = false,
    /** What the extension says of the stream; the engines that look at it themselves ignore this. */
    val type: Streamable.SourceType = Streamable.SourceType.Progressive,
)

/** Snapshot of the low-level player state. Times are in milliseconds. */
data class EngineState(
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val bufferedMs: Long = 0,
    val isPaused: Boolean = true,
    val isBuffering: Boolean = false,
    val isIdle: Boolean = true,
)

sealed interface EngineEvent {
    data object Loaded : EngineEvent
    data object Ended : EngineEvent
    /** [unreadable]: the sound was there but in no known format, the same address will not do better. */
    data class Error(val message: String, val unreadable: Boolean = false) : EngineEvent
}

/** What the decoder actually plays, reported by the engine. */
data class AudioFormat(val codec: String?, val bitrateBps: Long?, val sampleRateHz: Int?) {
    /** Badge for the player bar: "FLAC", "FLAC · 96 kHz", "MP3 320 kbps", "AAC 256 kbps"… */
    fun label(): String? {
        val name = codec?.substringBefore('_')?.substringBefore(' ')?.uppercase()?.takeIf { it.isNotBlank() } ?: return null
        val pretty = when (name) {
            "PCM", "PCM_S16LE", "PCM_S24LE" -> "WAV"
            "VORBIS" -> "OGG"
            else -> name
        }
        if (pretty in LOSSLESS) {
            val rate = sampleRateHz?.takeIf { it > 48_000 }?.let { " · ${it / 1000} kHz" }.orEmpty()
            return pretty + rate
        }
        val kbps = bitrateBps?.takeIf { it > 0 }?.let { nominalKbps(it / 1000.0) } ?: return pretty
        return "$pretty $kbps kbps"
    }

    companion object {
        private val LOSSLESS = setOf("FLAC", "ALAC", "WAV", "APE", "WAVPACK", "TTA")
        private val NOMINAL = listOf(32, 48, 64, 96, 128, 160, 192, 224, 256, 320)

        /** Snaps a measured bitrate to the usual nominal value when it is within 8 %. */
        fun nominalKbps(measured: Double): Int =
            NOMINAL.minBy { kotlin.math.abs(it - measured) }.takeIf { kotlin.math.abs(it - measured) <= it * 0.08 }
                ?: kotlin.math.round(measured).toInt()
    }
}

/** Audio-effect settings applied by the engine. */
data class AudioEffects(
    val speed: Double = 1.0,
    val pitchWithSpeed: Boolean = false,
    val skipSilence: Boolean = false,
    val bassBoostDb: Int = 0,
    /** Adapts the bass boost to each track: full on tracks with little bass, lighter on bass-heavy ones. */
    val adaptiveBass: Boolean = false,
    /** Gain in dB for each band of [EQ_BANDS_HZ]. */
    val equalizerDb: List<Int> = List(EQ_BANDS_HZ.size) { 0 },
    val equalizerEnabled: Boolean = false,
    /** Professional parametric equalizer, applied after the simple one. */
    val parametric: ParametricEq = ParametricEq(),
    /** Measures the output level, for the tests that listen to the engine (costs a little CPU, off by default). */
    val visualizer: Boolean = false,
) {
    companion object {
        val EQ_BANDS_HZ = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        const val MIN_SPEED = 0.1
        const val MAX_SPEED = 64.0
        const val MAX_GAIN_DB = 15
    }
}

/** Platform media engine (libmpv on desktop). Implementations must be thread-safe. */
interface AudioEngine : AutoCloseable {
    val state: StateFlow<EngineState>
    val events: SharedFlow<EngineEvent>

    /** What the live stream being heard says it is playing (ICY titles, tags of Ogg stations); null when it says nothing. */
    val streamTitle: StateFlow<StreamTitle?> get() = NO_TITLE

    /** Time of the first sound in the stream itself, in seconds, for a second reader of the same station; null when unknown. */
    fun streamStart(): Double? = null

    fun load(source: EngineSource, startMs: Long = 0, play: Boolean = true)
    fun play()
    fun pause()
    fun stop()
    fun seekTo(positionMs: Long)
    fun setVolume(percent: Int)
    fun setEffects(effects: AudioEffects)

    /** Loudness on top of the volume, which does not move: 1 for all of it, 0.1 for a tenth of the sound (-20 dB). Kept until the next call. */
    fun setGain(gain: Double) {}

    /** Native window handle for video output, or null to disable video. */
    fun setVideoWindow(handle: Long?)

    /** Output level of the last audio frame, 0..1 (needs [AudioEffects.visualizer]); null when unknown. */
    fun level(): Float? = null

    /** Format of the audio being decoded (codec, bitrate, sample rate), once known. */
    fun audioFormat(): AudioFormat? = null

    /**
     * Technical details for the resource monitor, as label / value pairs (network speed of the
     * engine's own cache, seconds buffered, audio output). Read on demand, only while the
     * monitor's detail panel is open.
     */
    fun diagnostics(): List<Pair<String, String>> = emptyList()

    /** Raw engine properties by their own names, for the debug telemetry. */
    fun properties(): Map<String, String> = emptyMap()

    /** Bytes per second the engine is downloading by itself (streams it opens directly), or null. */
    fun networkRate(): Long? = null

    /**
     * Energy saver: report the position and the buffered time less often, so the player
     * repaints less often during playback. Audio is not affected.
     */
    fun setLowPower(enabled: Boolean) {}

    private companion object {
        val NO_TITLE = MutableStateFlow<StreamTitle?>(null)
    }
}

/** Labels of [AudioEngine.diagnostics] entries that the monitor formats itself. */
object EngineDiagnostics {
    /** Value: bytes per second. */
    const val DOWNLOAD = "Engine download"
}
