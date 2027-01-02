package dev.echodesktop.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import dev.echodesktop.core.playback.AdvertEar
import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.HeardAdverts
import dev.echodesktop.core.playback.LiveSound
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow

/**
 * Recognises the adverts of a station by their sound, on this computer and without any network: each second, a model
 * that knows sounds in general (CED, Apache 2.0 licence, in [models]) describes the last five; a small one trained on
 * French stations (tools/advert_model.py) tells adverts from it, and from the twenty seconds before.
 */
class StationEar(private val live: LiveSound, private val models: File) : AdvertEar {
    private val log = LoggerFactory.getLogger(StationEar::class.java)
    val isAvailable: Boolean get() = File(models, MODEL).isFile

    override fun listen(source: EngineSource): Flow<HeardAdverts> = flow {
        if (!isAvailable) return@flow
        open()?.use { session ->
            val seconds = Seconds()
            var judge = Judge()
            live.listen(source).collect { piece ->
                // Another connection, or a piece that was missed: what came before says nothing of what follows.
                if (seconds.add(piece.connection, piece.atMs, piece.samples)) {
                    if (judge.areAdverts) emit(HeardAdverts(piece.atMs, false))
                    judge = Judge()
                    session.forget()
                }
                while (true) {
                    val endMs = seconds.endMs
                    val sound = seconds.next() ?: break
                    if (judge.hear(session.describe(sound))) emit(HeardAdverts(endMs - BEHIND_MS, judge.areAdverts))
                }
            }
        }
    }.flowOn(Dispatchers.Default)

    private fun open(): Session? = try {
        Session(models)
    } catch (e: OrtException) {
        log.warn("The adverts cannot be recognised by their sound", e)
        null
    } catch (e: LinkageError) { // ONNX Runtime is missing, or not made for this computer.
        log.warn("The adverts cannot be recognised by their sound", e)
        null
    }

    /** The sound by steps of one second, [WINDOW] samples at a time. */
    internal class Seconds {
        private var connection = 0L
        private val held = FloatArray(WINDOW * 2)
        private var size = 0
        private var startMs = 0.0

        /** When the sound given by [next] ends. */
        val endMs: Double get() = startMs + WINDOW * 1000.0 / LiveSound.RATE

        /** True when it does not follow what came before. */
        fun add(connection: Long, atMs: Double, samples: FloatArray): Boolean {
            val follows = connection == this.connection && abs(startMs + size * 1000.0 / LiveSound.RATE - atMs) < GAP_MS
            val isNew = !follows && size > 0
            if (!follows) { this.connection = connection; size = 0; startMs = atMs }
            samples.copyInto(held, size, 0, minOf(samples.size, held.size - size))
            size += minOf(samples.size, held.size - size)
            return isNew
        }

        fun next(): FloatArray? {
            if (size < WINDOW) return null
            val sound = held.copyOf(WINDOW)
            held.copyInto(held, 0, LiveSound.RATE, size)
            size -= LiveSound.RATE
            startMs += 1000
            return sound
        }
    }

    /** What a model says of a sound, in [SIZE] numbers. */
    internal class Session(models: File) : AutoCloseable {
        private val environment = OrtEnvironment.getEnvironment().also { it.setTelemetry(false) }
        private val model = OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(1)
            options.setInterOpNumThreads(1)
            environment.createSession(File(models, MODEL).path, options)
        }
        private val fourier = Fourier(FRAME)
        private val hann = hann(FRAME)
        private val bands = bands()
        private val re = FloatArray(FRAME)
        private val im = FloatArray(FRAME)
        private val powers = Array(FRAMES) { FloatArray(BANDS) }
        private var known = false
        private val input = nativeFloats(BANDS * FRAMES)

        fun forget() { known = false }

        /** [sound]: five seconds, one after the sound of the previous call. */
        fun describe(sound: FloatArray): FloatArray {
            if (known) {
                // All but the edges, where the sound is mirrored, was measured a second ago.
                val first = Array(STEP) { powers[it] }
                powers.copyInto(powers, 0, STEP, FRAMES)
                first.copyInto(powers, FRAMES - STEP)
                for (f in 0 until FRAMES) if (f < EDGE || f >= FRAMES - STEP - EDGE) measure(sound, f)
            } else for (f in 0 until FRAMES) measure(sound, f)
            known = true
            val floor = maxOf(powers.maxOf { it.max() }, LEAST)
            input.clear()
            for (b in 0 until BANDS) for (f in 0 until FRAMES) input.put(10 * log10(maxOf(powers[f][b], LEAST, floor * RANGE)))
            input.flip()
            return OnnxTensor.createTensor(environment, input, longArrayOf(1, BANDS.toLong(), FRAMES.toLong())).use { tensor ->
                model.run(mapOf("feats" to tensor)).use { all -> FloatArray(SIZE).also { (all[0] as OnnxTensor).floatBuffer.get(it) } }
            }
        }

        private fun measure(sound: FloatArray, frame: Int) {
            val start = frame * HOP - FRAME / 2
            for (i in 0 until FRAME) {
                val at = start + i
                re[i] = sound[if (at < 0) -at else if (at >= sound.size) 2 * (sound.size - 1) - at else at] * hann[i]
                im[i] = 0f
            }
            fourier.transform(re, im)
            val out = powers[frame]
            for ((b, band) in bands.withIndex()) {
                var sum = 0f
                for (k in band.second.indices) { val at = band.first + k; sum += band.second[k] * (re[at] * re[at] + im[at] * im[at]) }
                out[b] = sum
            }
        }

        /** Triangles spread as the ear hears (mel scale): their first frequency and their weights. */
        private fun bands(): List<Pair<Int, FloatArray>> {
            val top = 2595 * log10(1 + LiveSound.RATE / 2.0 / 700)
            val edges = DoubleArray(BANDS + 2) { 700 * (10.0.pow(top * it / (BANDS + 1) / 2595) - 1) }
            return (0 until BANDS).map { b ->
                val weights = FloatArray(FRAME / 2 + 1) { k ->
                    val hz = k * LiveSound.RATE.toDouble() / FRAME
                    minOf((hz - edges[b]) / (edges[b + 1] - edges[b]), (edges[b + 2] - hz) / (edges[b + 2] - edges[b + 1])).coerceAtLeast(0.0).toFloat()
                }
                val first = weights.indexOfFirst { it > 0 }.coerceAtLeast(0)
                first to weights.copyOfRange(first, weights.indexOfLast { it > 0 } + 1)
            }
        }

        override fun close() = model.close()
    }

    /** Tells adverts from the descriptions of the last seconds. */
    internal class Judge {
        private val past = ArrayDeque<FloatArray>()
        private val chances = ArrayDeque<Double>()
        var areAdverts = false
            private set

        /** One more second; true when the answer changes. */
        fun hear(now: FloatArray): Boolean {
            val chance = chance(now)
            chances.addLast(chance)
            if (chances.size > SMOOTH) chances.removeFirst()
            val smooth = chances.sum() / SMOOTH
            val was = areAdverts
            areAdverts = if (was) smooth > OFF else smooth > ON
            return was != areAdverts
        }

        /** How sure it is, from 0 to 1. */
        fun chance(now: FloatArray): Double {
            past.addLast(now)
            if (past.size > MEMORIES.max()) past.removeFirst()
            var sum = WEIGHTS[0].toDouble()
            for (i in 0 until SIZE) sum += WEIGHTS[1 + i] * now[i]
            for ((m, seconds) in MEMORIES.withIndex()) {
                val kept = minOf(seconds, past.size)
                for (s in past.size - kept until past.size) for (i in 0 until SIZE) sum += WEIGHTS[1 + (m + 1) * SIZE + i] * past[s][i] / kept
            }
            return 1 / (1 + exp(-sum))
        }
    }

    companion object {
        const val MODEL = "listen.int8.onnx"
        private const val WINDOW = 5 * LiveSound.RATE
        private const val GAP_MS = 60.0
        private const val FRAME = 512
        private const val HOP = 160
        private const val BANDS = 64
        private const val FRAMES = WINDOW / HOP + 1
        private const val STEP = LiveSound.RATE / HOP
        private const val EDGE = 2
        private const val LEAST = 1e-10f

        /** 120 dB under the loudest. */
        private const val RANGE = 1e-12f
        internal const val SIZE = 192

        // As in tools/advert_model.py, where they were chosen.
        private val MEMORIES = intArrayOf(3, 8, 20)
        private const val SMOOTH = 3
        private const val ON = 0.95
        private const val OFF = 0.5

        /** A change is only sure a few seconds later; the sound comes in a few seconds before it is heard. */
        private const val BEHIND_MS = 3_000.0

        private val WEIGHTS: FloatArray by lazy {
            val bytes = StationEar::class.java.getResourceAsStream("adverts.bin")!!.use { it.readBytes() }
            FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
        }
    }
}
