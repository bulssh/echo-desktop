package dev.echodesktop.telemetry

import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.EngineState
import dev.echodesktop.core.playback.QueueItem
import dev.echodesktop.core.telemetry.PlaybackProbe
import dev.echodesktop.core.telemetry.TrackUids
import java.util.UUID

/** One listening, from the request of the track to its end. */
internal data class PlaybackRecord(
    val playbackId: String,
    val trackUid: String,
    val item: QueueItem,
    val startedMs: Long,
    val reason: String,
    val origin: String,
    val startPositionMs: Long,
) {
    var track: Track = item.track
    var state = "resolving"
    var endedMs: Long? = null
    var endReason: String? = null
    var mode: String? = null
    var quality: String? = null
    var codec: String? = null
    var bitrateBps: Long? = null
    var sampleRateHz: Int? = null
    var durationMs: Long? = item.track.duration?.takeIf { it > 0 }
    var positionMs = startPositionMs
    var listenedNanos = 0L
    /** Same, multiplied by the speed: how much of the track was heard. */
    var contentNanos = 0.0
    var pausedNanos = 0L
    var bufferingNanos = 0L
    var stalledNanos = 0L
    var stalls = 0
    var pauses = 0
    var seeks = 0
    var retries = 0
    var errors = 0
    var lastError: String? = null
    var resolveMs: Long? = null
    var firstSoundMs: Long? = null

    val listenedMs: Long get() = listenedNanos / 1_000_000
    val listenedPct: Double? get() = durationMs?.let { (contentNanos / 1e4 / it).coerceAtMost(100.0) }
    val natural: Boolean get() = endReason == "natural"
    val completed: Boolean get() = listenedPct.let { if (it == null) natural else it >= 90 || natural && it >= 50 }
    val counted: Boolean
        get() = listenedMs >= ListeningSchema.COUNTED_MS || (durationMs ?: Long.MAX_VALUE) < 60_000 && (listenedPct ?: 0.0) >= 50
    /** The listener moved on before the end. */
    val skipped: Boolean get() = !completed && (endReason?.startsWith("skip") == true || endReason == "replaced")
}

/**
 * Turns the player's calls and the engine state into one [PlaybackRecord] at a time. The time
 * listened is the time spent in the "playing" state, so pauses, buffering and seeks don't count.
 */
internal class PlaybackTracker(
    private val nanos: () -> Long = System::nanoTime,
    private val clock: () -> Long = System::currentTimeMillis,
    private val speed: () -> Double = { 1.0 },
    /** Called with the record after a change: [Change.Progress] while it plays, [Change.Ended] once. */
    private val onChange: (PlaybackRecord, Change) -> Unit,
    private val event: (String, PlaybackRecord, Map<String, Any?>, Throwable?) -> Unit,
) : PlaybackProbe {
    enum class Change { Started, Track, Progress, Ended }

    private var current: PlaybackRecord? = null
    private var startedNanos = 0L
    private var lastNanos = 0L
    private var stateNanos = 0L
    /** The engine now holds the source of [current]: its state counts. */
    private var engineOwned = false

    val playbackId: String? @Synchronized get() = current?.playbackId
    val record: PlaybackRecord? @Synchronized get() = current

    @Synchronized
    override fun requested(item: QueueItem, reason: String, startMs: Long, play: Boolean, origin: String) {
        val open = current
        if (open != null && open.item.uid == item.uid && reason in SAME_PLAYBACK) {
            open.retries++
            engineOwned = false
            moveTo(open, "resolving", reason)
            return
        }
        if (open != null) finish(open, END_REASONS[reason] ?: "replaced")
        val record = PlaybackRecord(
            UUID.randomUUID().toString(), TrackUids.of(item.extensionId, item.track.id), item, clock(), reason, origin, startMs,
        )
        current = record
        engineOwned = false
        startedNanos = nanos()
        lastNanos = startedNanos
        stateNanos = startedNanos
        event("playback.started", record, mapOf("reason" to reason, "start_position_ms" to startMs, "play" to play,
            "context_type" to item.context?.let { it::class.simpleName }, "context_title" to item.context?.title), null)
        onChange(record, Change.Started)
    }

    private fun of(item: QueueItem) = current?.takeIf { it.item.uid == item.uid }

    @Synchronized
    override fun resolved(item: QueueItem, track: Track) {
        val record = of(item) ?: return
        record.track = track
        if (record.durationMs == null) record.durationMs = track.duration?.takeIf { it > 0 }
        onChange(record, Change.Track)
    }

    @Synchronized
    override fun loading(item: QueueItem, track: Track, source: EngineSource, mode: String, details: Map<String, Any?>) {
        val record = of(item) ?: return
        record.mode = mode
        record.quality = source.label
        if (record.resolveMs == null) record.resolveMs = sinceStart()
        engineOwned = true
        moveTo(record, "buffering", "source ready")
        event("playback.source", record, details + mapOf("mode" to mode, "url" to source.url, "label" to source.label,
            "is_video" to source.isVideo, "extra_audio" to source.externalAudio.size, "subtitles" to source.subtitles.size,
            "resolve_ms" to record.resolveMs), null)
        onChange(record, Change.Progress)
    }

    @Synchronized
    override fun format(item: QueueItem, codec: String?, bitrateBps: Long?, sampleRateHz: Int?) {
        val record = of(item) ?: return
        record.codec = codec
        record.bitrateBps = bitrateBps
        record.sampleRateHz = sampleRateHz
        event("playback.format", record, mapOf("codec" to codec, "bitrate_bps" to bitrateBps, "sample_rate_hz" to sampleRateHz), null)
    }

    @Synchronized
    override fun seek(fromMs: Long, toMs: Long) {
        val record = current ?: return
        record.seeks++
        event("playback.seek", record, mapOf("from_ms" to fromMs, "to_ms" to toMs, "delta_ms" to toMs - fromMs), null)
    }

    @Synchronized
    override fun error(item: QueueItem, stage: String, message: String, error: Throwable?, action: String) {
        val record = of(item) ?: return
        record.errors++
        record.lastError = message
        event("playback.error", record, mapOf("stage" to stage, "error" to message, "action" to action, "attempt" to record.retries + 1), error)
        onChange(record, Change.Progress)
    }

    @Synchronized
    override fun ended() {
        current?.let { finish(it, "natural") }
    }

    @Synchronized
    override fun stopped(reason: String) {
        current?.let { finish(it, reason) }
    }

    /** Called at each change of the engine state (several times a second while playing). */
    @Synchronized
    fun engine(state: EngineState) {
        val record = current ?: return
        if (!engineOwned || state.isIdle) return
        accumulate(record)
        record.positionMs = state.positionMs
        state.durationMs?.takeIf { it > 0 }?.let { record.durationMs = it }
        val next = when {
            state.isPaused -> "paused"
            state.isBuffering -> if (record.firstSoundMs == null) "buffering" else "stalled"
            else -> "playing"
        }
        if (next == record.state) return
        if (next == "playing" && record.firstSoundMs == null) {
            record.firstSoundMs = sinceStart()
            event("playback.first_sound", record, mapOf("first_sound_ms" to record.firstSoundMs, "resolve_ms" to record.resolveMs), null)
        }
        if (next == "paused") record.pauses++
        if (next == "stalled") record.stalls++
        moveTo(record, next, null)
        onChange(record, Change.Progress)
    }

    /** Brings the durations up to date; called by the sampler. */
    @Synchronized
    fun tick() {
        val record = current ?: return
        accumulate(record)
        onChange(record, Change.Progress)
    }

    private fun sinceStart() = (nanos() - startedNanos) / 1_000_000

    private fun accumulate(record: PlaybackRecord) {
        val now = nanos()
        // A longer gap means the computer slept: nothing was heard meanwhile.
        val dt = (now - lastNanos).let { if (it > MAX_GAP_NANOS) 0 else it }
        lastNanos = now
        when (record.state) {
            "playing" -> { record.listenedNanos += dt; record.contentNanos += dt * speed() }
            "paused" -> record.pausedNanos += dt
            "stalled" -> record.stalledNanos += dt
            else -> record.bufferingNanos += dt
        }
    }

    private fun moveTo(record: PlaybackRecord, state: String, reason: String?) {
        accumulate(record)
        val now = nanos()
        val from = record.state
        record.state = state
        event("playback.state", record, mapOf("from" to from, "to" to state, "previous_state_ms" to (now - stateNanos) / 1_000_000, "reason" to reason), null)
        stateNanos = now
    }

    private fun finish(record: PlaybackRecord, reason: String) {
        moveTo(record, "ended", reason)
        record.endReason = reason
        record.endedMs = clock()
        current = null
        engineOwned = false
        event("playback.ended", record, mapOf("reason" to reason, "listened_ms" to record.listenedMs, "listened_pct" to record.listenedPct,
            "end_position_ms" to record.positionMs, "duration_ms" to record.durationMs, "pauses" to record.pauses, "seeks" to record.seeks,
            "stalls" to record.stalls, "completed" to record.completed, "skipped" to record.skipped,
            "before_first_sound" to (record.firstSoundMs == null)), null)
        onChange(record, Change.Ended)
    }

    private companion object {
        val SAME_PLAYBACK = setOf("retry", "server")
        val END_REASONS = mapOf(
            "next" to "skip_next", "previous" to "skip_previous", "jump" to "skip_jump", "play" to "replaced", "radio" to "replaced",
            "auto" to "natural", "error" to "error", "removed" to "removed", "resume" to "replaced",
        )
        const val MAX_GAP_NANOS = 30_000_000_000L
    }
}
