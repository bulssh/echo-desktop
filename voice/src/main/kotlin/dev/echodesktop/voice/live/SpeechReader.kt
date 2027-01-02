package dev.echodesktop.voice.live

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp
import kotlin.math.ln

/** A piece of a word and when it was said, in milliseconds since the first sample. [sure] is between 0 and 1. */
internal class SpokenPiece(val text: String, val atMs: Double, val sure: Float)

/**
 * Writes what is said as it is said, on this computer, with the models of [folder] (streaming Zipformer transducers:
 * encoder, decoder and joiner). Each listening has its own; not for several threads at once.
 */
internal class SpeechReader(folder: File, private val environment: OrtEnvironment) : AutoCloseable {
    private val opened = ArrayList<OrtSession>()
    private val encoder: OrtSession
    private val decoder: OrtSession
    private val joiner: OrtSession
    private val pieces: List<String>

    init {
        try {
            encoder = open(File(folder, ENCODER)); decoder = open(File(folder, DECODER)); joiner = open(File(folder, JOINER))
        } catch (e: OrtException) { opened.forEach { it.close() }; throw e }
        pieces = File(folder, TOKENS).readLines().filter { ' ' in it }.associate { it.substringAfterLast(' ').toInt() to it.substringBeforeLast(' ') }.let { all -> List(all.keys.max() + 1) { all[it].orEmpty() } }
    }

    private val unknown = pieces.indexOf("<unk>")
    private val about = encoder.metadata.customMetadata
    private val windowFrames = about.getValue("T").toInt()
    private val stepFrames = about.getValue("decode_chunk_len").toInt()
    private val joined = joiner.metadata.customMetadata.getValue("joiner_dim").toInt()

    private val features = SpeechFeatures()
    private val sound = floats(windowFrames * SpeechFeatures.BANDS)
    private var rows = 0
    private var chunks = 0
    private var states: Map<String, OnnxTensor> = encoder.inputInfo.filterKeys { it != SOUND }.mapValues { (_, about) ->
        val info = about.info as TensorInfo
        val shape = LongArray(info.shape.size) { info.shape[it].coerceAtLeast(1) }
        val size = shape.fold(1L, Long::times).toInt()
        if (info.type == OnnxJavaType.INT64) OnnxTensor.createTensor(environment, LongBuffer.allocate(size), shape) else OnnxTensor.createTensor(environment, floats(size), shape)
    }

    /** What may have been said: the last pieces, which the next ones depend on, with how likely it is. */
    private class Guess(val last: Int, val before: Int, val score: Double, val said: List<Said>)
    private class Said(val piece: Int, val frame: Int, val sure: Float)

    private var guesses = listOf(Guess(BLANK, -1, 0.0, emptyList()))
    /** What the decoder made of the two last pieces. */
    private val contexts = HashMap<Long, FloatArray>()

    /** Milliseconds of sound that wait for the rest of their chunk. */
    val waitingMs: Int get() = rows * SpeechFeatures.FRAME_MS

    /**
     * Adds [samples]. True when more was understood: [take] then gives what is certain, and [maybe] the rest.
     */
    fun add(samples: FloatArray): Boolean {
        var read = false
        features.add(samples) { row ->
            sound.put(rows * SpeechFeatures.BANDS, row)
            if (++rows == windowFrames) {
                readChunk()
                read = true
                val kept = FloatArray((windowFrames - stepFrames) * SpeechFeatures.BANDS)
                sound.get(stepFrames * SpeechFeatures.BANDS, kept)
                sound.put(0, kept)
                rows = windowFrames - stepFrames
            }
        }
        return read
    }

    /** What all guesses agree on and was not given yet. */
    fun take(): List<SpokenPiece> {
        val best = best().said
        var n = 0
        while (guesses.all { it.said.size > n && it.said[n].piece == best[n].piece }) n++
        // The decoder looks at two pieces: nothing is lost by letting go of the others.
        guesses = guesses.map { Guess(it.last, it.before, it.score, it.said.drop(n)) }
        val top = guesses.maxOf { it.score }
        guesses = guesses.map { Guess(it.last, it.before, it.score - top, it.said) }
        return best.take(n).map(::piece)
    }

    fun maybe(): List<SpokenPiece> = best().said.map(::piece)

    private fun best() = guesses.maxBy { it.score }
    private fun piece(said: Said) = SpokenPiece(pieces[said.piece], said.frame * FRAME_MS, said.sure)

    private fun readChunk() {
        val input = OnnxTensor.createTensor(environment, sound.duplicate().rewind() as FloatBuffer, longArrayOf(1, windowFrames.toLong(), SpeechFeatures.BANDS.toLong()))
        val result = input.use { encoder.run(states + (SOUND to input)) }
        // The states stay in the memory of the library until the next chunk.
        states.values.forEach { it.close() }
        states = encoder.outputNames.filter { it != READ }.associate { it.removePrefix("new_") to result.get(it).get() as OnnxTensor }
        val out = (result.get(READ).get() as OnnxTensor).use { tensor -> tensor.floatBuffer.let { b -> FloatArray(b.remaining()).also(b::get) } }
        val frames = out.size / joined
        for (t in 0 until frames) readFrame(out, t, chunks * frames + t)
        chunks++
    }

    /** Keeps the [BEAM] most likely guesses after one more frame, each of them with one piece more or none. */
    private fun readFrame(out: FloatArray, t: Int, frame: Int) {
        val n = guesses.size
        val heard = FloatBuffer.allocate(n * joined)
        val context = FloatBuffer.allocate(n * joined)
        for (g in guesses) { heard.put(out, t * joined, joined); context.put(context(g)) }
        val shape = longArrayOf(n.toLong(), joined.toLong())
        val scores = OnnxTensor.createTensor(environment, heard.flip() as FloatBuffer, shape).use { a ->
            OnnxTensor.createTensor(environment, context.flip() as FloatBuffer, shape).use { b ->
                joiner.run(mapOf("encoder_out" to a, "decoder_out" to b)).use { r -> (r[0] as OnnxTensor).floatBuffer.let { f -> FloatArray(f.remaining()).also(f::get) } }
            }
        }
        val kinds = scores.size / n
        class Next(val from: Int, val piece: Int, val chance: Double, val score: Double)
        val next = ArrayList<Next>()
        for (i in 0 until n) {
            var top = Float.NEGATIVE_INFINITY
            for (k in 0 until kinds) top = maxOf(top, scores[i * kinds + k])
            var sum = 0.0
            for (k in 0 until kinds) sum += exp((scores[i * kinds + k] - top).toDouble())
            val whole = top + ln(sum)
            for (k in 0 until kinds) {
                val chance = scores[i * kinds + k] - whole
                val score = guesses[i].score + chance
                if (next.size == BEAM && score <= next.last().score) continue
                val at = next.indexOfFirst { it.score < score }.let { if (it < 0) next.size else it }
                next.add(at, Next(i, k, chance, score))
                if (next.size > BEAM) next.removeLast()
            }
        }
        val merged = LinkedHashMap<List<Int>, Guess>()
        for (c in next) {
            val g = guesses[c.from]
            val nothing = c.piece == BLANK || c.piece == unknown || c.piece >= pieces.size
            val new = if (nothing) Guess(g.last, g.before, c.score, g.said) else Guess(c.piece, g.last, c.score, g.said + Said(c.piece, frame, exp(c.chance).toFloat()))
            val key = new.said.map { it.piece }
            val same = merged[key]
            // Two ways to the same words: they count together.
            merged[key] = if (same == null) new else (if (same.score >= new.score) same else new).let { Guess(it.last, it.before, maxOf(same.score, new.score) + ln(1 + exp(-kotlin.math.abs(same.score - new.score))), it.said) }
        }
        guesses = merged.values.toList()
    }

    private fun context(guess: Guess): FloatArray {
        if (contexts.size > MOST_CONTEXTS) contexts.clear()
        return contexts.getOrPut(guess.before.toLong() shl 32 or (guess.last.toLong() and 0xffffffffL)) {
            OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(guess.before.toLong(), guess.last.toLong())), longArrayOf(1, 2)).use { y ->
                decoder.run(mapOf("y" to y)).use { r -> (r[0] as OnnxTensor).floatBuffer.let { f -> FloatArray(f.remaining()).also(f::get) } }
            }
        }
    }

    private fun open(file: File) = environment.openQuietly(file).also { opened += it }

    override fun close() {
        states.values.forEach { it.close() }
        opened.forEach { it.close() }
    }

    companion object {
        const val ENCODER = "encoder.onnx"
        const val DECODER = "decoder.onnx"
        const val JOINER = "joiner.onnx"
        const val TOKENS = "tokens.txt"
        /** One row of the encoder for four of sound. */
        const val FRAME_MS = 4.0 * SpeechFeatures.FRAME_MS
        private const val SOUND = "x"
        private const val READ = "encoder_out"
        private const val BLANK = 0
        private const val BEAM = 4
        private const val MOST_CONTEXTS = 4_000

        fun floats(count: Int): FloatBuffer = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    }
}

/** One thread, that of the caller: the music and the window come first. */
internal fun OrtEnvironment.openQuietly(file: File, more: (OrtSession.SessionOptions) -> Unit = {}): OrtSession = OrtSession.SessionOptions().use { options ->
    options.setIntraOpNumThreads(1)
    options.setInterOpNumThreads(1)
    options.setCPUArenaAllocator(false)
    more(options)
    createSession(file.path, options)
}
