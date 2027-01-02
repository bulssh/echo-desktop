package dev.echodesktop.playback

import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The last seconds of what the player received from a station, for readers beside it. Writing never waits: a reader
 * that is too late goes on with what is still there. Knows when each byte is heard, by counting the frames (MP3 and AAC).
 */
class LiveTap(private val size: Int = SIZE) {
    val connection = NUMBERS.incrementAndGet()
    private val kept = ByteArray(size)
    private val frames = FrameClock()
    private val lock = ReentrantLock()
    private val news = lock.newCondition()
    private var end = 0L
    private var closed = false

    fun write(bytes: ByteArray, offset: Int, length: Int) = lock.withLock {
        // A piece longer than what is kept does not happen: the relay reads 64 KB at most.
        val at = (end % size).toInt()
        val first = minOf(length, size - at)
        bytes.copyInto(kept, at, offset, offset + first)
        bytes.copyInto(kept, 0, offset + first, offset + length)
        frames.count(bytes, offset, length)
        end += length
        frames.forget(end - size)
        news.signalAll()
    }

    /** Something may still come. */
    val isOpen: Boolean get() = lock.withLock { !closed }

    fun close() = lock.withLock { closed = true; news.signalAll() }

    /**
     * Where a reader can start, and when that is heard: a quarter of what is kept is left out, or it would be gone
     * before the reader has come. Null when this cannot be told: the format is unknown and its start is gone.
     */
    fun start(): Pair<Long, Double>? = lock.withLock { if (end <= size * 3L / 4) 0L to 0.0 else frames.from(end - size * 3L / 4) }

    /** Copies what follows [from]; 0 when nothing came within [waitMs], -1 at the end of the station or when [from] is gone. */
    fun read(from: Long, into: ByteArray, waitMs: Long): Int = lock.withLock {
        if (from >= end && !closed) news.await(waitMs, TimeUnit.MILLISECONDS)
        if (from >= end) return@withLock if (closed) -1 else 0
        if (from < end - size) return@withLock -1
        val n = minOf(into.size.toLong(), end - from).toInt()
        val at = (from % size).toInt()
        val first = minOf(n, size - at)
        kept.copyInto(into, 0, at, at + first)
        kept.copyInto(into, first, 0, n - first)
        n
    }

    /** [source] with a copy of all that is read kept here. */
    fun on(source: InputStream): InputStream = object : FilterInputStream(source) {
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) write(b, off, it) }
    }

    companion object {
        private val NUMBERS = AtomicLong()

        /** 32 s at 128 kbps, 13 s at 320. */
        const val SIZE = 512 * 1024
    }
}

/** Finds the frames of an MP3 or AAC (ADTS) stream as it goes by: when each of them is heard. */
internal class FrameClock {
    private class Mark(val byte: Long, val ms: Double)

    private val head = ByteArray(HEAD)
    private var filled = 0
    private var at = 0L
    private var ms = 0.0
    private var skip = 0
    private val marks = ArrayDeque<Mark>()
    /** Kind of the frames, and how many came one after the other: a few bytes of music may look like the start of one. */
    private var kind = 0
    private var inRow = 0
    private var startMs = 0.0

    fun count(bytes: ByteArray, offset: Int, length: Int) {
        for (i in offset until offset + length) {
            at++
            if (skip > 0) { skip--; continue }
            head[filled++] = bytes[i]
            if (filled < HEAD) continue
            val frame = frame()
            if (frame == null || (inRow in 1..<SURE && frame.kind != kind)) {
                // Not here: one byte further.
                if (inRow in 1..<SURE) { marks.clear(); ms = startMs }
                inRow = 0
                head.copyInto(head, 0, 1)
                filled = HEAD - 1
                continue
            }
            if (inRow == 0) { kind = frame.kind; startMs = ms }
            inRow++
            marks += Mark(at - HEAD, ms)
            ms += frame.ms
            skip = frame.bytes - HEAD
            filled = 0
        }
    }

    /** The marks before [byte] are of no use any more. */
    fun forget(byte: Long) { while ((marks.firstOrNull() ?: return).byte < byte) marks.removeFirst() }

    /** The first frame that starts at [byte] or after it. */
    fun from(byte: Long): Pair<Long, Double>? = if (inRow < SURE) null else marks.firstOrNull { it.byte >= byte }?.let { it.byte to it.ms }

    private class Frame(val kind: Int, val bytes: Int, val ms: Double)

    private fun frame(): Frame? {
        fun b(i: Int) = head[i].toInt() and 0xff
        if (b(0) != 0xff || b(1) and 0xe0 != 0xe0) return null
        val layer = b(1) shr 1 and 3
        if (layer == 0) { // ADTS
            if (b(1) and 0xf0 != 0xf0) return null
            val rate = AAC_RATES.getOrNull(b(2) shr 2 and 15) ?: return null
            val bytes = (b(3) and 3 shl 11) or (b(4) shl 3) or (b(5) shr 5)
            if (bytes <= HEAD) return null
            return Frame(-(b(2) shr 2 and 15) - 1, bytes, 1024 * 1000.0 * ((b(6) and 3) + 1) / rate)
        }
        if (layer != 1) return null // Only layer III is used by radios.
        val version = b(1) shr 3 and 3
        val rateIndex = b(2) shr 2 and 3
        val bitrate = b(2) shr 4
        if (version == 1 || rateIndex == 3 || bitrate == 0 || bitrate == 15) return null
        val one = version == 3
        val rate = MP3_RATES[rateIndex] / when (version) { 3 -> 1; 2 -> 2; else -> 4 }
        val samples = if (one) 1152 else 576
        val bytes = samples / 8 * 1000 * (if (one) MP3_BITRATES else MP3_LOW_BITRATES)[bitrate] / rate + (b(2) shr 1 and 1)
        return Frame(version * 4 + rateIndex + 1, bytes, samples * 1000.0 / rate)
    }

    private companion object {
        const val HEAD = 7
        const val SURE = 4
        val AAC_RATES = listOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)
        val MP3_RATES = intArrayOf(44_100, 48_000, 32_000)
        val MP3_BITRATES = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
        val MP3_LOW_BITRATES = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
    }
}
