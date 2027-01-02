package dev.echodesktop.voice.live

import ai.onnxruntime.OrtEnvironment
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Measures with real models and recordings, which are not in the repository: ECHO_SPEECH_MODEL is the folder of a model,
 * ECHO_SPEECH a folder of 16 kHz wav files, ECHO_SPEECH_OUT the file for what is understood.
 */
class RealSpeechTest {
    @Test
    fun `what is said is written`() {
        val env = System.getenv()
        assumeTrue(env["ECHO_SPEECH_MODEL"] != null)
        val files = File(env.getValue("ECHO_SPEECH")).listFiles { f -> f.extension == "wav" }!!.sorted().take(env["ECHO_SPEECH_COUNT"]?.toInt() ?: 20)
        var spent = 0L
        var length = 0.0
        File(env.getValue("ECHO_SPEECH_OUT")).printWriter().use { out ->
            for (file in files) {
                val bytes = file.readBytes()
                val at = bytes.indices.first { String(bytes, it, 4, Charsets.ISO_8859_1) == "data" } + 8
                val shorts = ByteBuffer.wrap(bytes, at, bytes.size - at).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val samples = FloatArray(shorts.remaining() + 48_000) { if (it < shorts.remaining()) shorts[it] / 32768f else 0f }
                SpeechReader(File(env.getValue("ECHO_SPEECH_MODEL")), OrtEnvironment.getEnvironment()).use { reader ->
                    val start = System.nanoTime()
                    val said = ArrayList<SpokenPiece>()
                    for (i in samples.indices step 1600) if (reader.add(samples.copyOfRange(i, minOf(i + 1600, samples.size)))) said += reader.take()
                    said += reader.maybe()
                    spent += System.nanoTime() - start
                    length += samples.size / 16_000.0
                    out.println(file.name + "\t" + said.joinToString("") { it.text }.replace('▁', ' ').trim() + "\t" + said.joinToString(" ") { "%.2f".format(it.sure) })
                }
            }
        }
        println("MEASURE ${files.size} files, ${"%.0f".format(length)} s of sound, ${"%.3f".format(spent / 1e9 / length)} of real time")
    }
}
