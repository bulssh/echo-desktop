package dev.echodesktop.app.platform

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Process
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.extractor.DefaultExtractorsFactory
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.voice.VoiceListener
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Writes the sound of a file or of an address as the listening wants it: two channels of 16-bit samples at 44.1 kHz. */
@OptIn(UnstableApi::class)
internal object SongDecoder {
    private const val WAIT_US = 10_000L

    /** The sound comes as the player downloads it, which it does by parts and not while it is paused. The end of the listening closes the stream. */
    private const val PATIENCE_MS = 30 * 60_000

    /**
     * The lowest priority of Java is the one of background work: Android may leave it the smallest processor cores, where
     * a song could take longer to hear than to play. This one still gives way to the music and the screen.
     */
    const val PRIORITY = 5

    fun decode(source: String, target: File, stopped: () -> Boolean): Boolean {
        Process.setThreadPriority(PRIORITY)
        val http = DefaultHttpDataSource.Factory().setReadTimeoutMs(PATIENCE_MS)
        val extractor = MediaExtractorCompat(DefaultExtractorsFactory(), DefaultDataSource.Factory(EchoApplication.instance, http))
        try {
            extractor.setDataSource(if ("://" in source) source.toUri() else File(source).toUri(), 0)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return false
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            // Media3 asks for what the file has: Android 12 and later then give 24 bits, more than the listening needs.
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                BufferedOutputStream(target.outputStream()).use { out -> return run(extractor, codec, format, out, stopped) }
            } finally {
                codec.release()
            }
        } finally {
            extractor.release()
        }
    }

    private fun run(extractor: MediaExtractorCompat, codec: MediaCodec, format: MediaFormat, out: OutputStream, stopped: () -> Boolean): Boolean {
        val info = MediaCodec.BufferInfo()
        var writer = Writer(format, out)
        var fed = false
        // At the end of a FLAC, Media3 gives the last part again and again (seen in 1.8.0): without this, a song never ends.
        val repeats = format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_FLAC
        var lastTime = -1L
        while (!stopped()) {
            if (!fed) {
                val index = codec.dequeueInputBuffer(WAIT_US)
                if (index >= 0) {
                    val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    val time = if (size < 0) 0 else extractor.sampleTime
                    fed = size < 0 || (repeats && time <= lastTime)
                    lastTime = time
                    codec.queueInputBuffer(index, 0, if (fed) 0 else size, if (fed) 0 else time, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    if (!fed) extractor.advance()
                }
            }
            val index = codec.dequeueOutputBuffer(info, if (fed) WAIT_US else 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) writer = Writer(codec.outputFormat, out)
            if (index < 0) continue
            val buffer = codec.getOutputBuffer(index)!!
            buffer.position(info.offset).limit(info.offset + info.size)
            writer.write(buffer)
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
        return false
    }

    /** Brings what the phone decodes to two channels at 44.1 kHz, one sample after the other. */
    private class Writer(format: MediaFormat, private val out: OutputStream) {
        private val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        private val step = format.getInteger(MediaFormat.KEY_SAMPLE_RATE) / VoiceListener.RATE.toDouble()
        private val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT

        init { check(encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT) { "sound of an unknown kind: $encoding" } }

        /** Place of the next sample to write, from the last one of the previous part, which is at 0. */
        private var at = 1.0
        private var lastLeft = 0f
        private var lastRight = 0f

        fun write(buffer: ByteBuffer) {
            buffer.order(ByteOrder.nativeOrder())
            val samples: FloatArray
            if (encoding == AudioFormat.ENCODING_PCM_FLOAT) samples = buffer.asFloatBuffer().let { b -> FloatArray(b.remaining()).also(b::get) }
            else {
                val shorts = buffer.asShortBuffer().let { b -> ShortArray(b.remaining()).also(b::get) }
                samples = FloatArray(shorts.size) { shorts[it] / FULL }
            }
            val frames = samples.size / channels
            if (frames == 0) return
            fun left(i: Int) = if (i == 0) lastLeft else samples[(i - 1) * channels]
            fun right(i: Int) = if (i == 0) lastRight else samples[(i - 1) * channels + if (channels > 1) 1 else 0]
            val bytes = ByteBuffer.allocate(((frames / step).toInt() + 2) * BYTES).order(ByteOrder.LITTLE_ENDIAN)
            while (at <= frames) {
                val i = at.toInt().coerceAtMost(frames - 1)
                val part = (at - i).toFloat()
                bytes.putShort(short(left(i) + (left(i + 1) - left(i)) * part)).putShort(short(right(i) + (right(i + 1) - right(i)) * part))
                at += step
            }
            at -= frames
            lastLeft = left(frames)
            lastRight = right(frames)
            out.write(bytes.array(), 0, bytes.position())
        }

        private fun short(value: Float): Short = (value * FULL).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

        private companion object {
            const val FULL = 32768f
            const val BYTES = 4
        }
    }
}
