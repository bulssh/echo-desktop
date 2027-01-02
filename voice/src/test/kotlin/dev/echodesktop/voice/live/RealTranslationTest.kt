package dev.echodesktop.voice.live

import ai.onnxruntime.OrtEnvironment
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/** With a real model, which is not in the repository: ECHO_TRANSLATION is its folder, ECHO_TEXTS a file with a text on each line. */
class RealTranslationTest {
    @Test
    fun `texts are translated`() {
        val env = System.getenv()
        assumeTrue(env["ECHO_TRANSLATION"] != null)
        val begin = System.nanoTime()
        Translator(File(env.getValue("ECHO_TRANSLATION")), OrtEnvironment.getEnvironment()).use { translator ->
            val opened = System.nanoTime()
            val texts = File(env.getValue("ECHO_TEXTS")).readLines()
            File(env.getValue("ECHO_TEXTS") + ".out").writeText(texts.joinToString("\n") { translator.translate(it) })
            println("MEASURE opened in ${(opened - begin) / 1_000_000} ms, ${(System.nanoTime() - opened) / 1_000_000 / texts.size} ms per text")
        }
    }
}
