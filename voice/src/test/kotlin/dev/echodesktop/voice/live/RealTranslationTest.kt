package dev.echodesktop.voice.live

import ai.onnxruntime.OrtEnvironment
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/** With a real model, which is not in the repository: ECHO_TRANSLATION is its folder, or one that holds several, ECHO_TEXTS a file with a text on each line. */
class RealTranslationTest {
    @Test
    fun `texts are translated`() {
        val env = System.getenv()
        assumeTrue(env["ECHO_TRANSLATION"] != null)
        val texts = File(env.getValue("ECHO_TEXTS")).readLines()
        val folder = File(env.getValue("ECHO_TRANSLATION"))
        for (model in if (File(folder, "model.bin").exists()) listOf(folder) else folder.listFiles()!!.filter { it.isDirectory }.sorted()) {
            val begin = System.nanoTime()
            Translator(model, OrtEnvironment.getEnvironment()).use { translator ->
                val opened = System.nanoTime()
                val translated = texts.map { translator.translate(it) }
                File(env.getValue("ECHO_TEXTS") + ".${model.name}").writeText(translated.joinToString("\n"))
                println("MEASURE ${model.name}: opened in ${(opened - begin) / 1_000_000} ms, ${(System.nanoTime() - opened) / 1_000_000 / texts.size} ms per text; ${translated.last()}")
            }
        }
    }
}
