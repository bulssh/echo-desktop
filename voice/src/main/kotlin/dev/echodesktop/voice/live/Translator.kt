package dev.echodesktop.voice.live

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxTensorLike
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Translates short texts on this computer, with a model of Firefox kept in [folder]. Not for several threads at once. */
internal class Translator(folder: File, private val environment: OrtEnvironment) : AutoCloseable {
    private val pieces = SentencePieces(File(folder, PIECES))
    private val weights = HashMap<String, OnnxTensor>()
    private val reader: OrtSession
    private val writer: OrtSession
    private val width: Int
    private val layers: Int
    private val kept = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, String>) = size > KEPT
    }

    init {
        val model = MarianModel(File(folder, MODEL))
        width = model.width
        val kind = if (width == SMALL) "tiny" else "base"
        fun open(name: String): OrtSession {
            val graph = javaClass.getResourceAsStream("/translation/$name.onnx")!!.readBytes()
            val wanted = javaClass.getResourceAsStream("/translation/$name.txt")!!.bufferedReader().readLines()
            val given = wanted.associateWith { weights.getOrPut(it) { model.numbers(it).let { n -> if (n.onBytes) OnnxTensor.createTensor(environment, n.bytes, n.shape, OnnxJavaType.UINT8) else OnnxTensor.createTensor(environment, n.bytes.asFloatBuffer(), n.shape) } } }
            return OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(1)
                options.setInterOpNumThreads(1)
                options.setCPUArenaAllocator(false)
                options.addExternalInitializers(given as Map<String, OnnxTensorLike>)
                environment.createSession(graph, options)
            }
        }
        reader = open("$kind-reader")
        writer = open("$kind-writer")
        layers = writer.inputNames.count { it.startsWith("state") }
    }

    fun translate(text: String): String = if (text.isBlank()) "" else kept.getOrPut(text) { write(text) }

    private fun write(text: String): String {
        val ids = pieces.encode(text).let { it.copyOf(minOf(it.size, LONGEST)) } + END
        val time = longArrayOf(ids.size.toLong())
        val out = ArrayList<Int>()
        longs(LongArray(ids.size) { ids[it].toLong() }, time).use { words -> floats(FloatArray(ids.size) { it.toFloat() }, time).use { at ->
            reader.run(mapOf("ids" to words, "at" to at)).use { read ->
                val context = reader.outputNames.associateWith { read.get(it).get() as OnnxTensor }
                val one = longArrayOf(1)
                var states = (1..layers).associate { "state$it" to floats(FloatArray(width), longArrayOf(1, width.toLong())) }
                var before: OrtSession.Result? = null
                var last = 0
                val most = ids.size * 2 + 10
                while (out.size < most) {
                    val result = longs(longArrayOf(last.toLong()), one).use { word -> floats(floatArrayOf(out.size.toFloat()), one).use { at -> floats(floatArrayOf(if (out.isEmpty()) 0f else 1f), longArrayOf()).use { first ->
                        writer.run(context + states + mapOf("ids" to word, "at" to at, "first" to first))
                    } } }
                    if (before == null) states.values.forEach { it.close() } else before.close()
                    before = result
                    last = (result.get("word").get() as OnnxTensor).longBuffer.get(0).toInt()
                    if (last == END) break
                    out += last
                    states = (1..layers).associate { "state$it" to result.get("next$it").get() as OnnxTensor }
                }
                before?.close()
            }
        } }
        return pieces.decode(out)
    }

    private fun floats(values: FloatArray, shape: LongArray) = OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), shape)
    private fun longs(values: LongArray, shape: LongArray) = OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape)

    override fun close() {
        reader.close()
        writer.close()
        weights.values.forEach { it.close() }
    }

    companion object {
        const val MODEL = "model.bin"
        const val PIECES = "pieces.spm"
        private const val END = 0
        private const val SMALL = 256
        private const val LONGEST = 120
        private const val KEPT = 50
    }
}
