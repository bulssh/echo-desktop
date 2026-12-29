package dev.echodesktop.app.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.echodesktop.core.AppConfig
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.AudioEngine
import dev.echodesktop.core.playback.AudioFormat
import dev.echodesktop.core.playback.EngineEvent
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.EngineState
import dev.echodesktop.core.playback.StreamTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File

/** Plays with Media3, Android's own player. It is only touched from the main thread; the functions of this class can be called from any. */
@OptIn(UnstableApi::class)
class Media3Engine(context: Context, private val config: AppConfig) : AudioEngine {
    private val log = LoggerFactory.getLogger(Media3Engine::class.java)
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val effects = EffectsProcessor()

    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state
    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<EngineEvent> = _events
    private val _title = MutableStateFlow<StreamTitle?>(null)
    override val streamTitle: StateFlow<StreamTitle?> = _title

    private var source: EngineSource? = null
    private var loaded = false
    private var looked = false
    private var looking: Job? = null
    private var tickMs = TICK_MS
    @Volatile private var format: AudioFormat? = null

    private val player: ExoPlayer by lazy(::build)

    init {
        current = this
        onMain { player }
    }

    private fun onMain(block: () -> Unit) { if (Looper.myLooper() == main.looper) block() else main.post(block) }

    private fun build(): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(app) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(effects)).build()
        }
        val load = DefaultLoadControl.Builder().setTargetBufferBytes(config.playback.bufferMb.coerceAtMost(MAX_BUFFER_MB) * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false).build()
        return ExoPlayer.Builder(app, renderers).setLoadControl(load)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build().apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                addListener(Listener())
            }
    }

    override fun load(source: EngineSource, startMs: Long, play: Boolean) = onMain {
        looking?.cancel()
        this.source = source
        loaded = false
        looked = false
        format = null
        _title.value = null
        _state.value = EngineState(positionMs = startMs, isPaused = !play, isBuffering = true, isIdle = false)
        open(source, source.type.mimeType(), startMs, play)
    }

    private fun open(source: EngineSource, mimeType: String?, startMs: Long, play: Boolean) {
        val factory = mediaSources(source.headers)
        fun one(url: String, type: String?): MediaSource = factory.createMediaSource(MediaItem.Builder().setUri(address(url)).setMimeType(type).build())
        val media = one(source.url, mimeType).let { first ->
            if (source.externalAudio.isEmpty()) first else MergingMediaSource(first, *source.externalAudio.map { one(it, null) }.toTypedArray())
        }
        if (source.isLive || startMs <= 0) player.setMediaSource(media) else player.setMediaSource(media, startMs)
        player.playWhenReady = play
        player.prepare()
    }

    private fun mediaSources(headers: Map<String, String>): DefaultMediaSourceFactory {
        val timeout = config.playback.networkTimeoutSeconds * 1000
        val agent = headers.entries.firstOrNull { it.key.equals("user-agent", true) }?.value
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(timeout).setReadTimeoutMs(timeout)
            .setUserAgent(agent ?: "Echo").setDefaultRequestProperties(headers.filterKeys { !it.equals("user-agent", true) })
        return DefaultMediaSourceFactory(DefaultDataSource.Factory(app, http)).setLoadErrorHandlingPolicy(Refusals)
    }

    /** An address that is refused stays refused: Echo asks for another one at once, instead of trying it again for four seconds. */
    private object Refusals : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val status = generateSequence<Throwable>(info.exception) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            return if (status in 400..499 && status != 408 && status != 429) C.TIME_UNSET else super.getRetryDelayMsFor(info)
        }
    }

    private fun address(url: String) = if ("://" in url) url.toUri() else File(url).toUri()

    private fun Streamable.SourceType.mimeType(): String? = when (this) {
        Streamable.SourceType.HLS -> MimeTypes.APPLICATION_M3U8
        Streamable.SourceType.DASH -> MimeTypes.APPLICATION_MPD
        else -> null
    }

    override fun play() = onMain { player.play(); publish() }
    override fun pause() = onMain { player.pause(); publish() }
    override fun stop() = onMain {
        looking?.cancel()
        source = null
        player.stop()
        player.clearMediaItems()
        _title.value = null
        _state.value = EngineState(isPaused = _state.value.isPaused)
    }

    override fun seekTo(positionMs: Long) = onMain {
        if (source?.isLive == true) return@onMain
        player.seekTo(positionMs.coerceAtLeast(0))
        publish()
    }

    /** The buttons of the phone set the volume. */
    override fun setVolume(percent: Int) = Unit

    override fun setEffects(effects: AudioEffects) {
        this.effects.set(effects)
        onMain {
            val speed = effects.speed.toFloat().coerceIn(MIN_SPEED, MAX_SPEED)
            player.playbackParameters = PlaybackParameters(speed, if (effects.pitchWithSpeed) speed else 1f)
            player.skipSilenceEnabled = effects.skipSilence
        }
    }

    /** The video goes to [show] instead. */
    override fun setVideoWindow(handle: Long?) = Unit

    fun show(view: SurfaceView) = onMain { video(true); player.setVideoSurfaceView(view) }
    fun hide(view: SurfaceView) = onMain { player.clearVideoSurfaceView(view); video(false) }
    private fun video(shown: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !shown).build()
    }

    override fun level(): Float? = effects.level
    override fun audioFormat(): AudioFormat? = format

    override fun setLowPower(enabled: Boolean) { tickMs = if (enabled) LOW_POWER_TICK_MS else TICK_MS }

    override fun close() = onMain {
        scope.cancel()
        main.removeCallbacks(tick)
        player.release()
    }

    private val tick = object : Runnable {
        override fun run() {
            publish()
            if (player.isPlaying || player.playbackState == Player.STATE_BUFFERING) main.postDelayed(this, tickMs)
        }
    }

    private fun follow() {
        main.removeCallbacks(tick)
        tick.run()
    }

    private fun publish() {
        if (source == null) return
        val step = player.playbackState
        _state.value = EngineState(
            // An error, or the end, leaves the position where the sound stopped.
            positionMs = if (step == Player.STATE_IDLE) _state.value.positionMs else player.currentPosition.coerceAtLeast(0),
            durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 && source?.isLive != true },
            bufferedMs = player.bufferedPosition.coerceAtLeast(0),
            isPaused = !player.playWhenReady,
            isBuffering = step == Player.STATE_BUFFERING,
            isIdle = looking?.isActive != true && (step == Player.STATE_IDLE || step == Player.STATE_ENDED),
        )
    }

    private inner class Listener : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            follow()
            when (playbackState) {
                Player.STATE_READY -> {
                    format = player.audioFormat?.toAudioFormat()
                    if (!loaded) { loaded = true; _events.tryEmit(EngineEvent.Loaded) }
                }
                Player.STATE_ENDED -> if (source != null) _events.tryEmit(EngineEvent.Ended)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = follow()
        override fun onIsPlayingChanged(isPlaying: Boolean) = follow()

        override fun onPlayerError(error: PlaybackException) {
            val failed = source ?: return
            val unknown = error.errorCode in UNKNOWN_FORMAT
            log.warn("Playback error {}: {}", error.errorCodeName, error.cause?.message ?: error.message)
            if (unknown && !loaded && !looked && "://" in failed.url) return look(failed, error)
            report(error, unknown)
        }

        override fun onMetadata(metadata: Metadata) {
            val live = source?.takeIf { it.isLive } ?: return
            val entries = (0 until metadata.length()).map(metadata::get)
            val station = entries.filterIsInstance<IcyHeaders>().firstNotNullOfOrNull { it.name } ?: _title.value?.station
            val comments = entries.filterIsInstance<VorbisComment>().associate { it.key.uppercase() to it.value }
            val text = entries.filterIsInstance<IcyInfo>().firstNotNullOfOrNull { it.title }
                ?: comments["TITLE"]?.let { title -> listOfNotNull(comments["ARTIST"], title).joinToString(" - ") }
            if (text != null || station != null) _title.value = StreamTitle(live.url, text ?: _title.value?.text.orEmpty(), station)
        }
    }

    private fun report(error: PlaybackException, unreadable: Boolean) {
        publish()
        _events.tryEmit(EngineEvent.Error(error.cause?.message ?: error.message ?: error.errorCodeName, unreadable))
    }

    /** What was opened as sound is maybe a list that leads to it, as radios often give. */
    private fun look(failed: EngineSource, error: PlaybackException) {
        val paused = !player.playWhenReady
        looking = scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { StreamLists.look(failed.url, failed.headers) }.getOrNull() }
            if (source !== failed) return@launch
            looking = null
            if (found == null) return@launch report(error, true)
            log.info("The stream is a list: opened as {}", found.type)
            // Only once: a list that leads to another list is not followed for ever.
            looked = true
            open(failed.copy(url = found.url), found.type.mimeType(), 0, !paused)
        }
        publish()
    }

    private fun Format.toAudioFormat() = AudioFormat(
        codec = when (sampleMimeType) {
            MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2, MimeTypes.AUDIO_MPEG_L1 -> "mp3"
            MimeTypes.AUDIO_AAC -> "aac"
            MimeTypes.AUDIO_RAW, MimeTypes.AUDIO_WAV -> "pcm"
            else -> sampleMimeType?.substringAfter('/')
        },
        bitrateBps = listOf(averageBitrate, bitrate, peakBitrate).firstOrNull { it > 0 }?.toLong(),
        sampleRateHz = sampleRate.takeIf { it > 0 },
    )

    companion object {
        /** The one engine of the application, for the video. */
        @Volatile var current: Media3Engine? = null
            private set

        private const val TICK_MS = 250L
        private const val LOW_POWER_TICK_MS = 500L
        private const val MIN_SPEED = 0.1f
        private const val MAX_SPEED = 8f
        private const val MAX_BUFFER_MB = 32
        private val UNKNOWN_FORMAT = setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )
    }
}
