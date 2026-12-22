package dev.echodesktop.core.telemetry

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.QueueItem
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListSet

/**
 * Entry point of the local debug telemetry (docs/TELEMETRIE.md). This file only holds the
 * interface: the recorder itself lives in the `:telemetry` module, which development builds
 * package and release builds do not. Without it [backend] stays null and every call below is a
 * null check.
 *
 * Nothing recorded here ever leaves the computer.
 */
object Telemetry {
    @Volatile
    var backend: TelemetryBackend? = null

    /** What the application is showing, copied on every event and sample. */
    val state = TelemetryState()

    /** Frames drawn since the last sample. */
    val frames = FrameStats()

    private const val FACTORY = "dev.echodesktop.telemetry.DevTelemetryFactory"
    private const val ACTION_WINDOW_NANOS = 1_500_000_000L

    /** Loads the recorder when this build ships it. Returns false in a release build. */
    fun install(environment: TelemetryEnvironment): Boolean {
        if (backend != null) return true
        val factory = try {
            Class.forName(FACTORY).getDeclaredConstructor().newInstance() as TelemetryFactory
        } catch (_: ClassNotFoundException) {
            return false
        }
        backend = factory.create(environment)
        return true
    }

    inline fun event(name: String, fill: TelemetryEvent.() -> Unit = {}) {
        val b = backend ?: return
        if (b.recording) b.record(TelemetryEvent(name).apply(fill))
    }

    /** Very frequent or bulky events, recorded only while the detailed trace mode is on. */
    inline fun trace(name: String, fill: TelemetryEvent.() -> Unit = {}) {
        val b = backend ?: return
        if (b.recording && b.tracing) b.record(TelemetryEvent(name).apply(fill))
    }

    /** An explicit taste signal (like, save, playlist, download, share), kept for the Wrapped registry. */
    fun preference(kind: String, value: Boolean, extensionId: String, item: EchoMediaItem) {
        backend?.preference(kind, value, extensionId, item)
    }

    // ---- Where a command comes from ------------------------------------------------------------

    private val originOfThread = ThreadLocal<String?>()

    /** Origin of the command being handled on this thread ("ui" when nothing says otherwise). */
    val origin: String get() = originOfThread.get() ?: "ui"

    /** Marks everything [block] does on this thread as coming from [origin] (keyboard, media_key, tray…). */
    fun <T> from(origin: String, block: () -> T): T {
        val before = originOfThread.get()
        originOfThread.set(origin)
        try {
            return block()
        } finally {
            if (before == null) originOfThread.remove() else originOfThread.set(before)
        }
    }

    private class Action(val id: String, val atNanos: Long)

    @Volatile
    private var lastAction: Action? = null

    /** A click or a shortcut: events of the next second and a half carry its id. */
    fun markUiAction(id: String) {
        lastAction = Action(id, System.nanoTime())
    }

    fun currentUiAction(): String? = lastAction?.takeIf { System.nanoTime() - it.atNanos < ACTION_WINDOW_NANOS }?.id

    /** A visible feature whose cost is worth attributing (lyrics, visualizer, mini player…). */
    fun feature(name: String, active: Boolean) {
        if (backend == null) return
        if (if (active) state.features.add(name) else state.features.remove(name)) {
            event("ui.feature") { this["feature"] = name; this["active"] = active }
        }
    }
}

/** One structured event. Properties are plain values (string, number, boolean, list or map). */
class TelemetryEvent(val name: String, val atMs: Long = System.currentTimeMillis()) {
    val atNanos: Long = System.nanoTime()
    val thread: String = Thread.currentThread().name
    val origin: String = Telemetry.origin
    var uiActionId: String? = Telemetry.currentUiAction()

    /** Critical events are written at once and never dropped when the recorder is overloaded. */
    var critical: Boolean = false
    var ok: Boolean? = null
    var durationMs: Long? = null
    var message: String? = null
    var error: Throwable? = null
    var playbackId: String? = null
    var trackUid: String? = null
    var requestId: String? = null
    var queueOpId: String? = null
    var downloadId: String? = null
    var extensionOpId: String? = null
    val props: LinkedHashMap<String, Any?> = LinkedHashMap()

    operator fun set(key: String, value: Any?) {
        if (value != null) props[key] = value
    }

    /** Names the track the event is about. */
    fun track(extensionId: String, track: Track) {
        trackUid = TrackUids.of(extensionId, track.id)
        this["title"] = track.title
        this["artists"] = track.artists.joinToString("; ") { it.name }
        this["source"] = extensionId
    }
}

/** Written by the interface, read when an event or a sample is recorded. */
class TelemetryState {
    @Volatile var screen: String = "none"
    @Volatile var window: String = "starting"
    val features: MutableSet<String> = ConcurrentSkipListSet()
}

/** Draw times of the frames of the main window. Written by the UI thread, drained by the sampler. */
class FrameStats {
    data class Summary(val count: Int, val p50Ms: Double, val p95Ms: Double, val maxMs: Double, val slow: Int)

    private val nanos = LongArray(CAPACITY)
    private var count = 0
    private var slow = 0

    @Synchronized
    fun add(drawNanos: Long) {
        if (count < CAPACITY) nanos[count] = drawNanos
        count++
        if (drawNanos > SLOW_NANOS) slow++
    }

    @Synchronized
    fun drain(): Summary? {
        if (count == 0) return null
        val kept = nanos.copyOf(minOf(count, CAPACITY)).apply { sort() }
        fun at(share: Double) = kept[((kept.size - 1) * share).toInt()] / 1e6
        return Summary(count, at(0.5), at(0.95), at(1.0), slow).also { count = 0; slow = 0 }
    }

    private companion object {
        const val CAPACITY = 1_024
        const val SLOW_NANOS = 16_700_000L
    }
}

/** What the recorder needs to know about the running application. */
data class TelemetryEnvironment(
    /** `%LOCALAPPDATA%\EchoDesktop` (or its equivalent). */
    val dataRoot: java.io.File,
    val appVersion: String,
    val arguments: List<String>,
    val launchedAtMs: Long,
    /** "user", "autostart", "link", "file"… */
    val launchSource: String,
)

interface TelemetryFactory {
    fun create(environment: TelemetryEnvironment): TelemetryBackend
}

/** Implemented by the `:telemetry` module. No method may block or throw. */
interface TelemetryBackend : AutoCloseable {
    val recording: Boolean
    val tracing: Boolean
    val playback: PlaybackProbe
    val console: TelemetryConsole

    fun record(event: TelemetryEvent)
    fun preference(kind: String, value: Boolean, extensionId: String, item: EchoMediaItem)

    /** A line of a native library's own log ([source]: "mpv"…). */
    fun log(source: String, level: String, logger: String, message: String)

    /** Engine readings that the sampler and the playback tracker poll. */
    fun attach(sources: TelemetrySources)

    /** Settings, extensions, screens…: stored with the session. */
    fun sessionDetails(kind: String, values: Map<String, Any?>)

    /** Watches the UI thread: [post] must run its argument on it. */
    fun watchUi(thread: Thread, post: (Runnable) -> Unit)

    /** Clean end of the session. */
    fun close(reason: String)
    override fun close() = close("quit")
}

class TelemetrySources(
    val engineState: kotlinx.coroutines.flow.StateFlow<dev.echodesktop.core.playback.EngineState>?,
    val engineProperties: () -> Map<String, String>,
    val engineRate: () -> Long?,
    val volume: () -> Int,
    val speed: () -> Double,
    /** Extra values for each sample, such as the energy saver state. */
    val ecoMode: () -> Boolean = { false },
)

/**
 * Follows one listening at a time. Called by the player in the order things happen; the time
 * really listened comes from the engine state, not from these calls.
 */
interface PlaybackProbe {
    /** [item] becomes the current track. [reason]: play, next, previous, jump, auto, retry, server, radio… */
    fun requested(item: QueueItem, reason: String, startMs: Long, play: Boolean, origin: String = "ui") {}

    /** The extension answered with the full [track]. */
    fun resolved(item: QueueItem, track: Track) {}

    /** The engine was handed the source. [mode]: local, download, stream or live. */
    fun loading(item: QueueItem, track: Track, source: EngineSource, mode: String, details: Map<String, Any?>) {}
    fun format(item: QueueItem, codec: String?, bitrateBps: Long?, sampleRateHz: Int?) {}
    fun seek(fromMs: Long, toMs: Long) {}
    fun error(item: QueueItem, stage: String, message: String, error: Throwable?, action: String) {}

    /** The track played to its end by itself. */
    fun ended() {}

    /** Playback stops without another track replacing it. */
    fun stopped(reason: String) {}

    companion object {
        val None = object : PlaybackProbe {}
    }
}

/** Stable identifiers of tracks across sessions. */
object TrackUids {
    private const val MAX_CACHED = 5_000
    private val cache = ConcurrentHashMap<String, String>()

    /** The same track of the same source always gets the same uid. */
    fun of(extensionId: String, trackId: String): String {
        val key = "$extensionId\u0000$trackId"
        cache[key]?.let { return it }
        if (cache.size > MAX_CACHED) cache.clear()
        return hash("trk", key).also { cache[key] = it }
    }

    /**
     * Groups the same song coming from several sources: by ISRC when known, else by title and
     * first artist without case, accents or punctuation.
     */
    fun canonical(title: String, artist: String?, isrc: String?): String {
        val code = isrc?.uppercase()?.filter(Char::isLetterOrDigit)?.takeIf { it.length == ISRC_LENGTH }
        return if (code != null) "isrc_$code" else hash("sng", plain(title) + "\u0000" + plain(artist.orEmpty()))
    }

    private fun plain(text: String) = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
        .filter(Char::isLetterOrDigit).ifEmpty { text }

    private fun hash(prefix: String, text: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray())
        return prefix + "_" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private const val ISRC_LENGTH = 12
}
