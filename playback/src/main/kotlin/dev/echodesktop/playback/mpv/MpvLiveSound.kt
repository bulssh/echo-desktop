package dev.echodesktop.playback.mpv

import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.LivePiece
import dev.echodesktop.core.playback.LiveSound
import dev.echodesktop.playback.LiveTap
import dev.echodesktop.playback.StreamProxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import org.slf4j.LoggerFactory
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes stations with an mpv of its own, which writes into a file of [folder] instead of playing. It reads what the
 * player has received when that goes through [proxy], and otherwise (stations in pieces, HLS) opens the same address.
 */
class MpvLiveSound(
    private val proxy: StreamProxy, private val folder: File, private val scope: CoroutineScope,
    /** Time that the first sound of the player has in its stream, in seconds: two readers of the same pieces agree on it. */
    private val playerStart: () -> Double?,
    /** Sound kept in one file before the next one: 10 min are 19 MB. */
    private val fileSamples: Int = 600 * LiveSound.RATE,
) : LiveSound {
    private val log = LoggerFactory.getLogger(MpvLiveSound::class.java)
    @Volatile private var refused: String? = null
    @Volatile private var cleaned = false
    private var shared: Pair<String, SharedFlow<LivePiece?>>? = null

    /** The end of the sound is a null for all. */
    override fun listen(source: EngineSource): Flow<LivePiece> = flow {
        val all = synchronized(this@MpvLiveSound) {
            shared?.takeIf { it.first == source.url }?.second
                ?: decoded(source).shareIn(scope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), RECENT_PIECES).also { shared = source.url to it }
        }
        all.buffer(LATE_PIECES, BufferOverflow.DROP_OLDEST).takeWhile { it != null }.collect { emit(it!!) }
    }

    private fun decoded(source: EngineSource): Flow<LivePiece?> = flow<LivePiece?> {
        val tap = opened(source)
        val start = tap?.start()
        if (tap != null && start == null || tap == null && proxy.owns(source.url)) {
            if (refused != source.url) log.info("The sound of this station cannot be read beside the player")
            refused = source.url
            return@flow
        }
        val address = if (tap != null) proxy.replay(tap, start!!.first) else source.url
        try {
            decode(source.copy(url = address), tap?.connection ?: -System.nanoTime(), start?.second)
        } finally {
            if (tap != null) proxy.unfollow(address)
        }
    }.onCompletion { if (it == null) emit(null) }
        .flowOn(Dispatchers.IO)

    /** What the player receives: it has often not asked for it yet when somebody listens. */
    private suspend fun opened(source: EngineSource): LiveTap? {
        if (!proxy.owns(source.url)) return null
        val until = System.nanoTime() + OPENING_MS * 1_000_000
        var known: LiveTap? = null
        while (System.nanoTime() < until) {
            known = proxy.tap(source.url)?.takeIf { it.isOpen }
            if (known?.start() != null) break
            delay(OPENING_TICK_MS)
        }
        return known
    }

    /** [startMs] is when the first sample is heard; null when mpv has to tell. */
    private suspend fun kotlinx.coroutines.flow.FlowCollector<LivePiece?>.decode(source: EngineSource, connection: Long, startMs: Double?) {
        folder.mkdirs()
        // Left by an Echo that was stopped at once.
        if (!cleaned) folder.listFiles { f -> f.name.startsWith(PREFIX) }?.forEach { it.delete() }
        cleaned = true
        val lib = MpvLibrary.load()
        val ctx = lib.mpv_create() ?: return
        var number = 0
        fun next() = File(folder, "$PREFIX$connection-${number++}.raw")
        var file = next()
        var input: RandomAccessFile? = null
        fun property(name: String) = lib.mpv_get_property_string(ctx, name)?.let { p -> try { p.getString(0, "UTF-8") } finally { lib.mpv_free(p) } }
        try {
            val options = mapOf(
                "config" to "no", "ytdl" to "no", "load-scripts" to "no", "terminal" to "no", "vid" to "no", "sid" to "no",
                "ao" to "pcm", "ao-pcm-file" to file.absolutePath, "ao-pcm-waveheader" to "no", "user-agent" to "EchoDesktop",
                "audio-format" to "s16", "audio-samplerate" to "${LiveSound.RATE}", "audio-channels" to "mono",
                // Nothing is waited for: what comes in goes out.
                "cache" to if (startMs == null) "yes" else "no", "demuxer-max-bytes" to "4MiB", "demuxer-max-back-bytes" to "0", "cache-pause" to "no", "network-timeout" to "30",
            )
            for ((name, value) in options) check(lib.mpv_set_option_string(ctx, name, value) >= 0) { "mpv refuses $name=$value" }
            check(lib.mpv_initialize(ctx) >= 0) { "mpv does not start" }
            if (source.headers.isNotEmpty()) lib.mpv_set_property_string(ctx, "http-header-fields", source.headers.entries.joinToString(",") { (k, v) -> "$k: $v".replace("\\", "\\\\").replace(",", "\\,") })
            check(lib.mpv_command(ctx, arrayOf("loadfile", source.url, null)) >= 0) { "mpv does not open the station" }
            var origin = startMs
            var given = 0L
            var inFile = 0L
            var following: File? = null
            var ended = false
            val bytes = ByteArray(PIECE * 2)
            while (currentCoroutineContext().isActive) {
                val event = MpvEvent(lib.mpv_wait_event(ctx, if (ended) 0.0 else WAIT_S))
                if (event.event_id == MpvLibrary.EVENT_SHUTDOWN) ended = true
                // A list of pieces leads to another file.
                if (event.event_id == MpvLibrary.EVENT_END_FILE && event.data?.let { MpvEventEndFile(it).reason } != MpvLibrary.END_REASON_REDIRECT) ended = true
                // The next file is there: this one is complete.
                val whole = ended || following?.exists() == true
                val open = input ?: (if (file.exists()) RandomAccessFile(file, "r").also { input = it } else null)
                while (open != null) {
                    val n = minOf(open.length() / 2 - inFile, PIECE.toLong()).toInt()
                    if (n <= 0) break
                    open.readFully(bytes, 0, n * 2)
                    val sound = ByteBuffer.wrap(bytes, 0, n * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val from = origin ?: offset(property("demuxer-start-time")?.toDoubleOrNull()).also { origin = it }
                    emit(LivePiece(connection, from + given * 1000.0 / LiveSound.RATE, FloatArray(n) { sound[it] / 32768f }))
                    inFile += n
                    given += n
                }
                // The sound may end just after a change of file: what is in the next one counts too.
                if (ended && following?.exists() != true) break
                if (whole) {
                    input?.close()
                    input = null
                    file.delete()
                    file = following!!
                    following = null
                    inFile = 0
                } else if (following == null && inFile >= fileSamples) {
                    following = next().also { lib.mpv_set_property_string(ctx, "ao-pcm-file", it.absolutePath) }
                    lib.mpv_command(ctx, arrayOf("ao-reload", null))
                }
            }
        } catch (e: IllegalStateException) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            log.warn("Cannot decode a station: {}", e.message)
        } finally {
            input?.close()
            lib.mpv_terminate_destroy(ctx)
            folder.listFiles { f -> f.name.startsWith("$PREFIX$connection-") }?.forEach { it.delete() }
        }
    }

    /** Both readers may have started at another piece of the station. */
    private fun offset(own: Double?): Double {
        val player = playerStart()
        return if (own == null || player == null) 0.0 else ((own - player) * 1000).takeIf { kotlin.math.abs(it) < FAR_MS } ?: 0.0
    }

    private companion object {
        const val PREFIX = "station-"
        /** At most 0.1 s in one piece. */
        const val PIECE = LiveSound.RATE / 10
        const val WAIT_S = 0.04
        const val LATE_PIECES = 600
        /** Given at once to who comes after another listener: about 8 s, part of which was not heard yet. */
        const val RECENT_PIECES = 80
        /** As long as a slow station may take to answer. */
        const val OPENING_MS = 30_000L
        const val OPENING_TICK_MS = 50L
        const val FAR_MS = 3_600_000.0
    }
}
