package dev.echodesktop.playback.mpv

import com.sun.jna.Pointer
import dev.echodesktop.core.playback.AudioEffects
import dev.echodesktop.core.playback.AudioEngine
import dev.echodesktop.core.playback.AudioFilters
import dev.echodesktop.core.playback.EngineEvent
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.EngineState
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.core.playback.SkippedSilence
import dev.echodesktop.core.playback.StreamTitle
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.slf4j.LoggerFactory
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToLong

/**
 * [AudioEngine] backed by libmpv. One mpv instance per engine; events are read on a
 * dedicated daemon thread and published as flows.
 */
class MpvEngine(
    /** Folder used by mpv for its own cache; null keeps everything in memory. */
    cacheDir: java.io.File? = null,
    /** mpv audio output driver; null lets mpv choose (WASAPI on Windows). */
    private val audioOutput: String? = null,
    /** Read-ahead buffer for network streams (configuration `playback.bufferMb`). */
    bufferMb: Int = 64,
    /** Seconds without data before a network stream fails (configuration `playback.networkTimeoutSeconds`). */
    networkTimeoutSeconds: Int = 30,
    /** How long a pause lasts before the system audio session is closed (see [releaseOutputIfPaused]). */
    private val releaseDelayMs: Long = RELEASE_DELAY_MS,
) : AudioEngine {
    private val log = LoggerFactory.getLogger(MpvEngine::class.java)
    private val lib = MpvLibrary.load()
    private val ctx: Pointer = lib.mpv_create() ?: error("mpv_create failed")
    private val closed = AtomicBoolean(false)
    private val _state = MutableStateFlow(EngineState())
    private val _events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 64)
    override val state: StateFlow<EngineState> = _state.asStateFlow()
    override val events: SharedFlow<EngineEvent> = _events.asSharedFlow()

    private val _streamTitle = MutableStateFlow<StreamTitle?>(null)
    override val streamTitle: StateFlow<StreamTitle?> = _streamTitle.asStateFlow()

    /** Address of the current file when it is a live stream, whose titles are read. */
    @Volatile
    private var liveUrl: String? = null

    @Volatile
    private var loading = false

    /**
     * What mpv opens for the latest `loadfile`: its number in mpv's playlist, or those of the files of a list (radio
     * addresses, and streams in pieces that mpv cannot read otherwise). An event of any other number belongs to an
     * earlier file: reporting it would make the player retry or skip the track the user has just picked.
     */
    private val entriesLock = Any()
    private var entries = LongRange.EMPTY
    private var entryStarted = false
    private var failureReported = false

    /** Guards [outputReleased] and the order of the pause / audio output changes. */
    private val outputLock = Any()

    /** True while mpv plays into its null output: Echo then holds no audio session in the system. */
    @Volatile
    internal var outputReleased = false
        private set

    /** [System.nanoTime] at which the current pause closes the audio output; null when nothing is due. */
    @Volatile
    private var releaseAt: Long? = null

    // Read by the event thread: set before it starts.
    private val silence = SkippedSilence()
    private var silenceCheckedAt = 0L
    @Volatile private var effects = AudioEffects()

    private val eventThread = Thread(::eventLoop, "mpv-events").apply { isDaemon = true }

    init {
        option("vid", "no")
        option("video", "no")
        option("idle", "yes")
        // mpv starts unpaused even with nothing loaded: the restored queue then looked like it was
        // playing (spinning vinyl, pause button). [load] sets the pause state of every file.
        option("pause", "yes")
        option("keep-open", "no")
        option("audio-display", "no")
        option("terminal", "no")
        option("input-default-bindings", "no")
        option("input-vo-keyboard", "no")
        option("osc", "no")
        option("ytdl", "no") // Extensions resolve streams; never run external tools.
        option("load-scripts", "no")
        option("config", "no")
        option("cache", "yes")
        option("demuxer-max-bytes", "${bufferMb}MiB")
        option("demuxer-max-back-bytes", "${(bufferMb / 2).coerceAtLeast(4)}MiB")
        option("network-timeout", networkTimeoutSeconds.toString())
        option("gapless-audio", "weak")
        option("audio-client-name", "Echo")
        option("user-agent", "EchoDesktop")
        audioOutput?.let { option("ao", it) }
        // Shared mode, and no silence sent while paused: other applications, and headphones connected
        // to a second device (Bluetooth multipoint), must be able to take over.
        option("audio-exclusive", "no")
        option("audio-stream-silence", "no")
        cacheDir?.let {
            it.mkdirs()
            option("demuxer-cache-dir", it.absolutePath)
        }
        check(lib.mpv_initialize(ctx) >= 0) { "mpv_initialize failed" }
        observe(1, "time-pos", MpvLibrary.FORMAT_DOUBLE)
        observe(2, "duration", MpvLibrary.FORMAT_DOUBLE)
        observe(3, "pause", MpvLibrary.FORMAT_FLAG)
        observe(4, "paused-for-cache", MpvLibrary.FORMAT_FLAG)
        observe(5, "idle-active", MpvLibrary.FORMAT_FLAG)
        observe(6, "demuxer-cache-time", MpvLibrary.FORMAT_DOUBLE)
        observe(7, "metadata", MpvLibrary.FORMAT_NONE)
        eventThread.start()
    }

    private fun option(name: String, value: String) {
        val rc = lib.mpv_set_option_string(ctx, name, value)
        if (rc < 0) log.warn("mpv option {}={} rejected: {}", name, value, lib.mpv_error_string(rc))
    }

    /** False when mpv refused the value. */
    private fun property(name: String, value: String): Boolean {
        if (closed.get()) return true
        val rc = lib.mpv_set_property_string(ctx, name, value)
        if (rc < 0) log.warn("mpv property {} rejected: {}", name, lib.mpv_error_string(rc))
        return rc >= 0
    }

    private fun observe(id: Long, name: String, format: Int) {
        lib.mpv_observe_property(ctx, id, name, format)
    }

    /** For commands whose failure is expected and handled (no warning in the log). */
    private fun quietCommand(vararg args: String): Boolean {
        if (closed.get()) return false
        return lib.mpv_command(ctx, arrayOf(*args, null)) >= 0
    }

    private fun command(vararg args: String): Int {
        if (closed.get()) return 0
        val rc = lib.mpv_command(ctx, arrayOf(*args, null))
        if (rc < 0) log.warn("mpv command {} failed: {}", args.firstOrNull(), lib.mpv_error_string(rc))
        return rc
    }

    override fun load(source: EngineSource, startMs: Long, play: Boolean) {
        require(source.url.isNotBlank()) { "empty url" }
        loading = true
        liveUrl = source.url.takeIf { source.isLive }
        _streamTitle.value = null
        silence.reset()
        property("start", if (startMs > 0) String.format(Locale.ROOT, "+%.3f", startMs / 1000.0) else "none")
        synchronized(outputLock) {
            // A file loaded paused must not open the audio device at all.
            if (outputReleased == play) selectOutput(released = !play)
            property("pause", if (play) "no" else "yes")
        }
        currentIsVideo = source.isVideo
        // Video is only decoded when a window is attached; otherwise mpv would open its own window.
        property("vid", if (source.isVideo && videoWindow != null) "auto" else "no")
        command("change-list", "http-header-fields", "clr", "")
        source.headers.forEach { (k, v) ->
            if (k.none { it == '\r' || it == '\n' || it == ':' } && v.none { it == '\r' || it == '\n' }) {
                command("change-list", "http-header-fields", "append", "$k: $v")
            }
        }
        _state.update { it.copy(positionMs = startMs, durationMs = null, isBuffering = true, isIdle = false) }
        syncChain()
        val rc = synchronized(entriesLock) {
            command("loadfile", source.url, "replace").also {
                val entry = if (it >= 0) stringProperty("playlist/0/id")?.toLongOrNull() else null
                entries = if (entry != null) entry..entry else LongRange.EMPTY
                entryStarted = false
                failureReported = false
            }
        }
        if (rc < 0) {
            // mpv refused the file outright: no START_FILE/END_FILE will follow, so report it here.
            loading = false
            _state.update { it.copy(isBuffering = false) }
            _events.tryEmit(EngineEvent.Error(lib.mpv_error_string(rc)))
            return
        }
        source.externalAudio.forEach { command("audio-add", it, "select") }
        source.subtitles.forEach { command("sub-add", it, "auto") }
    }

    override fun play() = synchronized(outputLock) {
        restoreOutput()
        property("pause", "no")
        Unit
    }

    override fun pause() { property("pause", "yes") }
    override fun stop() {
        liveUrl = null
        _streamTitle.value = null
        command("stop")
    }

    private fun selectOutput(released: Boolean) {
        // An empty list is mpv's default: it picks the system output (WASAPI on Windows).
        property("ao", if (released) "null" else audioOutput.orEmpty())
        outputReleased = released
        releaseAt = null
    }

    /** Changes the output of the open file. mpv drops the audio it had buffered, so the position is set again. */
    private fun switchOutput(released: Boolean) {
        val position = stringProperty("time-pos")?.toDoubleOrNull()?.plus(silence.skippedMs / 1000.0)
        syncChain()
        selectOutput(released)
        if (position != null) {
            silence.reset()
            command("seek", String.format(Locale.ROOT, "%.3f", position), "absolute+exact")
        }
    }

    private fun restoreOutput() {
        if (outputReleased) switchOutput(released = false)
    }

    /**
     * Pausing stops the audio stream at once, but mpv keeps the stopped stream open. After a short
     * delay (so that a quick pause / play stays instant) the output is closed for real: the system
     * then sees that Echo no longer uses the headphones. The file, its buffer and position are kept.
     */
    private fun releaseOutputIfPaused() {
        val due = releaseAt ?: return
        if (loading || System.nanoTime() - due < 0) return
        synchronized(outputLock) {
            releaseAt = null
            // Asked to mpv, not read from [state]: play() may have run since the last event.
            if (outputReleased || stringProperty("pause") != "yes") return
            switchOutput(released = true)
            log.debug("Audio output released (paused)")
        }
    }

    private fun onPauseChanged(paused: Boolean) {
        _state.update { it.copy(isPaused = paused) }
        if (paused) {
            releaseAt = System.nanoTime() + releaseDelayMs * 1_000_000
            return
        }
        synchronized(outputLock) {
            releaseAt = null
            // Unpaused by mpv itself (system media controls) and not through [play].
            if (stringProperty("pause") == "no") restoreOutput()
        }
    }

    override fun seekTo(positionMs: Long) {
        syncChain()
        silence.reset()
        command("seek", String.format(Locale.ROOT, "%.3f", positionMs.coerceAtLeast(0) / 1000.0), "absolute")
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0)) }
    }

    private val levelsLock = Any()
    private var fineStretch = true
    private var volumePercent = 100
    /** Limiter levels written in the `af` option, the ones mpv uses whenever it rebuilds the chain. */
    private var afLevels: AudioFilters.LimiterLevels? = null
    /** Levels of the running limiter, changed live by `af-command`. */
    private var liveLevels: AudioFilters.LimiterLevels? = null

    override fun setVolume(percent: Int) {
        val volume = percent.coerceIn(0, 100)
        synchronized(levelsLock) {
            volumePercent = volume
            writeVolume()
            if (afLevels == null) return
            val new = AudioFilters.limiterLevels(effects, outputGain())
            if (new == liveLevels) return
            // During playback, change the running limiter without rebuilding it (no gap). With
            // nothing playing there is no chain to command: rewrite the option instead.
            if (commandLimiter(liveLevels, new)) liveLevels = new else writeChain()
        }
    }

    @Volatile private var gain = 1.0

    override fun setGain(gain: Double) = synchronized(levelsLock) {
        this.gain = gain.coerceIn(0.0, 1.0)
        writeVolume()
    }

    /** mpv's volume is cubic. The limiter is left as it is: it guards against a sound that is too loud, and this one is lower. */
    private fun writeVolume() {
        property("volume", if (gain >= 1.0) volumePercent.toString() else num(volumePercent * Math.cbrt(gain)))
    }

    /**
     * Two commands: change first the level that goes down, so the instant between them is a
     * short dip, never a jump in loudness. False when there is no running chain.
     */
    private fun commandLimiter(old: AudioFilters.LimiterLevels?, new: AudioFilters.LimiterLevels): Boolean {
        val label = AudioFilters.LIMITER_LABEL
        // Target "alimiter": without it mpv reports the answer of the graph's last filter, an error.
        val levelIn = { quietCommand("af-command", label, "level_in", num(new.levelIn), "alimiter") }
        val levelOut = { quietCommand("af-command", label, "level_out", num(new.levelOut), "alimiter") }
        return if (old != null && new.levelOut < old.levelOut) levelOut() && levelIn() else levelIn() && levelOut()
    }

    /**
     * mpv rebuilds the filters from the `af` option on a new file, a seek and an output switch,
     * which drops what `af-command` changed. Write the current levels just before those, where
     * the rebuild happens anyway (no extra gap).
     */
    private fun syncChain() = synchronized(levelsLock) {
        if (afLevels != null && afLevels != AudioFilters.limiterLevels(effects, outputGain())) writeChain()
    }

    private fun writeChain(): String {
        var chain = AudioFilters.chain(effects, outputGain(), fineStretch)
        if (!property("af", chain) && fineStretch && AudioFilters.stretches(effects)) {
            // A libmpv built without Rubber Band refuses the whole chain: keep the other effects.
            log.warn("No Rubber Band in this libmpv: slowed playback uses mpv's own filter")
            fineStretch = false
            chain = AudioFilters.chain(effects, outputGain(), fineStretch)
            property("af", chain)
        }
        afLevels = if ("@${AudioFilters.LIMITER_LABEL}:" in chain) AudioFilters.limiterLevels(effects, outputGain()) else null
        liveLevels = afLevels
        return chain
    }

    override fun setEffects(effects: AudioEffects) {
        property("speed", AudioFilters.speed(effects))
        property("audio-pitch-correction", if (effects.pitchWithSpeed) "no" else "yes")
        synchronized(levelsLock) {
            // New filters count from zero: keep the place in the song by seeking there again.
            val skipped = silence.skippedMs
            val position = if (skipped > 0) stringProperty("time-pos")?.toDoubleOrNull()?.plus(skipped / 1000.0) else null
            this.effects = effects
            writeChain()
            if (position != null) seekTo((position * 1000).roundToLong())
        }
    }

    /**
     * Gain mpv applies after the filters: its volume, cubic. mpv multiplies the samples in the
     * output format, so samples above 1.0 survive only in float; with an integer output the
     * limiter must keep them at full scale (gain 1). Unknown before the first file: float is
     * what mpv uses on Windows (WASAPI shared mode).
     */
    private fun outputGain(): Double {
        val format = stringProperty("audio-out-params/format")
        if (format != null && !format.startsWith("float") && !format.startsWith("double")) return 1.0
        return (volumePercent / 100.0).let { it * it * it }
    }

    private fun num(v: Double) = String.format(Locale.ROOT, "%.6f", v)

    @Volatile private var videoWindow: Long? = null
    @Volatile private var currentIsVideo = false

    override fun setVideoWindow(handle: Long?) {
        // The video output is closed before the window changes, so mpv never draws into a destroyed window.
        property("vid", "no")
        videoWindow = handle
        property("wid", handle?.toString() ?: "-1")
        if (handle != null && currentIsVideo) property("vid", "auto")
    }

    /** mpv's own messages explain most playback failures. They are asked for only while the telemetry records. */
    private fun followTelemetry() {
        val wanted = Telemetry.backend?.recording == true
        if (wanted == messagesOn) return
        lib.mpv_request_log_messages(ctx, if (wanted) "info" else "no")
        messagesOn = wanted
    }

    private var messagesOn = false

    private fun eventLoop() {
        while (!closed.get()) {
            followTelemetry()
            val event = try {
                MpvEvent(lib.mpv_wait_event(ctx, 1.0))
            } catch (e: Throwable) {
                log.error("mpv event loop failure", e)
                break
            }
            when (event.event_id) {
                MpvLibrary.EVENT_NONE -> Unit
                MpvLibrary.EVENT_SHUTDOWN -> break
                MpvLibrary.EVENT_LOG_MESSAGE -> event.data?.let { data ->
                    val line = MpvEventLogMessage(data)
                    Telemetry.backend?.log("mpv", line.level.orEmpty(), line.prefix.orEmpty(), line.text.orEmpty().trim())
                }
                MpvLibrary.EVENT_START_FILE -> event.data?.let { data ->
                    val entry = data.getLong(0) // mpv_event_start_file has nothing else.
                    synchronized(entriesLock) { if (entry in entries) entryStarted = true }
                }
                MpvLibrary.EVENT_FILE_LOADED -> {
                    loading = false
                    property("start", "none")
                    _events.tryEmit(EngineEvent.Loaded)
                    readStreamTitle()
                }
                MpvLibrary.EVENT_PLAYBACK_RESTART -> _state.update { it.copy(isBuffering = false) }
                MpvLibrary.EVENT_END_FILE -> event.data?.let { onEndFile(MpvEventEndFile(it)) }
                MpvLibrary.EVENT_PROPERTY_CHANGE -> event.data?.let { onProperty(MpvEventProperty(it)) }
            }
            releaseOutputIfPaused()
        }
    }

    private fun stringProperty(name: String): String? {
        if (closed.get()) return null
        val p = lib.mpv_get_property_string(ctx, name) ?: return null
        return try { p.getString(0, "UTF-8") } finally { lib.mpv_free(p) }
    }

    /**
     * Text sent by a radio station. Few of them say in which encoding: what is not UTF-8 is
     * read as Windows-1252, the usual one.
     */
    private fun stationText(name: String): String? {
        if (closed.get()) return null
        val p = lib.mpv_get_property_string(ctx, name) ?: return null
        val bytes = try { p.getByteArray(0, p.indexOf(0, 0).toInt()) } finally { lib.mpv_free(p) }
        val text = try {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (_: java.nio.charset.CharacterCodingException) {
            String(bytes, charset("windows-1252"))
        }
        return text.takeIf { it.isNotBlank() }
    }

    private fun readStreamTitle() {
        val url = liveUrl ?: return
        // Still the tags of the previous file.
        if (!synchronized(entriesLock) { entryStarted }) return
        val text = stationText("metadata/by-key/icy-title")
            // Ogg stations have ordinary tags.
            ?: stationText("metadata/by-key/title")?.let { title -> listOfNotNull(stationText("metadata/by-key/artist"), title).joinToString(" - ") }
        val read = text?.let { StreamTitle(url, it, stationText("metadata/by-key/icy-name")) }
        if (liveUrl == url) _streamTitle.value = read
    }

    override fun audioFormat(): dev.echodesktop.core.playback.AudioFormat? {
        val codec = stringProperty("audio-codec-name") ?: return null
        return dev.echodesktop.core.playback.AudioFormat(
            codec,
            stringProperty("audio-bitrate")?.toDoubleOrNull()?.toLong(),
            stringProperty("audio-params/samplerate")?.toDoubleOrNull()?.toInt(),
        )
    }

    @Volatile private var positionStepMs = POSITION_STEP_MS
    @Volatile private var bufferStepMs = BUFFER_STEP_MS

    override fun setLowPower(enabled: Boolean) {
        positionStepMs = if (enabled) LOW_POWER_POSITION_STEP_MS else POSITION_STEP_MS
        bufferStepMs = if (enabled) LOW_POWER_BUFFER_STEP_MS else BUFFER_STEP_MS
    }

    override fun streamStart(): Double? = stringProperty("demuxer-start-time")?.toDoubleOrNull()

    override fun networkRate(): Long? = stringProperty("cache-speed")?.toDoubleOrNull()?.toLong()

    override fun diagnostics(): List<Pair<String, String>> {
        if (closed.get()) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        // Raw bytes per second: the monitor formats it like its other sizes.
        stringProperty("cache-speed")?.toDoubleOrNull()?.let { out += dev.echodesktop.core.playback.EngineDiagnostics.DOWNLOAD to it.toLong().toString() }
        stringProperty("demuxer-cache-duration")?.toDoubleOrNull()?.let { out += "Buffered ahead" to "%.1f s".format(it) }
        if (!outputReleased) stringProperty("current-ao")?.let { out += "Audio output" to it }
        val rate = stringProperty("audio-out-params/samplerate")
        val channels = stringProperty("audio-out-params/channel-count")
        val format = stringProperty("audio-out-params/format")
        if (rate != null) out += "Output format" to listOfNotNull("$rate Hz", channels?.let { "$it ch" }, format).joinToString(" · ")
        stringProperty("audio-codec-name")?.let { out += "Decoder" to it }
        return out
    }

    override fun properties(): Map<String, String> = TELEMETRY_PROPERTIES.mapNotNull { name -> stringProperty(name)?.let { name to it } }.toMap()

    override fun level(): Float? {
        if (closed.get()) return null
        val text = lib.mpv_get_property_string(ctx, "af-metadata/${AudioFilters.VISUALIZER_LABEL}") ?: return null
        return try {
            AudioFilters.levelFromAstats(text.getString(0, "UTF-8"))
        } finally {
            lib.mpv_free(text)
        }
    }

    private fun countSkippedSilence() {
        val now = System.nanoTime()
        if (!effects.skipSilence || now - silenceCheckedAt < SILENCE_CHECK_NS) return
        silenceCheckedAt = now
        val before = sampleCount(AudioFilters.SILENCE_IN_LABEL) ?: return
        val after = sampleCount(AudioFilters.SILENCE_OUT_LABEL) ?: return
        silence.update(before, after, stringProperty("audio-params/samplerate")?.toDoubleOrNull()?.toInt() ?: return)
        log.trace("Silence counters: {} {} -> {} ms", before, after, silence.skippedMs)
    }

    private fun sampleCount(label: String): Long? = stringProperty("af-metadata/$label")?.let(AudioFilters::sampleCount)

    private fun onEndFile(end: MpvEventEndFile) {
        when (end.reason) {
            MpvLibrary.END_REASON_EOF -> _events.tryEmit(EngineEvent.Ended)
            MpvLibrary.END_REASON_ERROR -> {
                val message = lib.mpv_error_string(end.error)
                val expected = synchronized(entriesLock) {
                    // The other addresses of a radio may answer; the pieces of a stream are all alike.
                    val lastChance = liveUrl == null || end.playlist_entry_id == entries.last
                    (end.playlist_entry_id in entries && lastChance && !failureReported).also { if (it) failureReported = true }
                }
                if (!expected) {
                    log.debug("Ignoring the error of a replaced file, or of one of several: {}", message)
                    return
                }
                // The rest of a list. Harmless if another file was asked for meanwhile: mpv keeps the current one.
                quietCommand("playlist-clear")
                loading = false
                // No PLAYBACK_RESTART will come for a file that failed: without this the play
                // button kept spinning. Idle in the same change: otherwise it looked like the first sound.
                _state.update { it.copy(isBuffering = false, isIdle = true) }
                log.warn("Playback error: {}", message)
                val unreadable = end.error == MpvLibrary.ERROR_UNKNOWN_FORMAT || end.error == MpvLibrary.ERROR_NOTHING_TO_PLAY
                _events.tryEmit(EngineEvent.Error(message, unreadable))
            }
            MpvLibrary.END_REASON_REDIRECT -> synchronized(entriesLock) {
                if (end.playlist_entry_id in entries && end.playlist_insert_num_entries > 0) {
                    entries = end.playlist_insert_id until end.playlist_insert_id + end.playlist_insert_num_entries
                    log.debug("The address is a list of {} files", end.playlist_insert_num_entries)
                }
            }
        }
    }

    private fun onProperty(p: MpvEventProperty) {
        val data = p.data
        when (p.name) {
            // mpv reports the position many times a second; every change repaints the player UI.
            // Steps of POSITION_STEP_MS keep the progress bar and lyrics in time at a fraction of the CPU.
            "time-pos" -> if (data != null) {
                countSkippedSilence()
                val ms = (data.getDouble(0) * 1000).roundToLong() + silence.skippedMs
                val step = if (liveUrl != null) maxOf(positionStepMs, LIVE_STEP_MS) else positionStepMs
                _state.update { if (ms >= it.positionMs && ms - it.positionMs < step) it else it.copy(positionMs = ms) }
            }
            "metadata" -> readStreamTitle()
            // The length of a live stream is what has been received of it: it changes with every packet, and every
            // change repaints the player UI. It says nothing to anyone.
            "duration" -> if (liveUrl == null) _state.update { it.copy(durationMs = data?.let { d -> (d.getDouble(0) * 1000).roundToLong() }) }
            "pause" -> if (data != null) onPauseChanged(data.getInt(0) != 0)
            "paused-for-cache" -> if (data != null) _state.update { it.copy(isBuffering = data.getInt(0) != 0) }
            "idle-active" -> if (data != null) _state.update { it.copy(isIdle = data.getInt(0) != 0 && !loading) }
            // Reported as the download goes (many times a second): rounded so the progress bar's
            // buffered part only repaints when it moves visibly.
            "demuxer-cache-time" -> if (data != null && liveUrl == null) {
                val step = bufferStepMs
                val ms = (data.getDouble(0) * 1000).roundToLong() / step * step
                _state.update { if (it.bufferedMs == ms) it else it.copy(bufferedMs = ms) }
            }
        }
    }

    companion object {
        /** Nobody shows the position in a live stream. */
        private const val LIVE_STEP_MS = 1_000L

        /** Loads the native library ahead of the first engine (from any thread). */
        fun preload() { MpvLibrary.load() }

        private const val CLOSE_TIMEOUT_MS = 2_000L

        /** Read a few times a minute by the debug telemetry. */
        private val TELEMETRY_PROPERTIES = listOf(
            "audio-codec-name", "audio-bitrate", "audio-params/samplerate", "audio-params/channel-count", "audio-params/format",
            "current-ao", "audio-device", "audio-out-params/samplerate", "audio-out-params/channel-count", "audio-out-params/format",
            "volume", "speed", "file-format", "file-size", "demuxer-cache-duration", "cache-speed", "cache-buffering-state", "paused-for-cache",
            "demuxer-via-network", "avsync", "decoder-frame-drop-count", "af",
        )
        private const val RELEASE_DELAY_MS = 2_000L
        private const val SILENCE_CHECK_NS = 100_000_000L
        private const val POSITION_STEP_MS = 200L
        private const val LOW_POWER_POSITION_STEP_MS = 500L
        private const val BUFFER_STEP_MS = 1_000L
        private const val LOW_POWER_BUFFER_STEP_MS = 5_000L
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            // The event thread also calls mpv: it must be done before the handle is destroyed.
            lib.mpv_wakeup(ctx)
            if (Thread.currentThread() !== eventThread) eventThread.join(CLOSE_TIMEOUT_MS)
            lib.mpv_terminate_destroy(ctx)
        }
    }
}
