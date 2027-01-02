package dev.echodesktop.voice

import dev.echodesktop.core.playback.EngineSource
import dev.echodesktop.core.playback.HeardAdverts
import dev.echodesktop.core.playback.LivePiece
import dev.echodesktop.core.playback.LiveSound
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StationEarTest {
    private val models = File("../app/resources/common/voice")

    /** The same sound as the one given to tools/advert_model.py for the numbers below. */
    private fun sound(seconds: Int): FloatArray {
        var v = 1L
        return FloatArray(seconds * LiveSound.RATE) { i ->
            v = (v * 1103515245 + 12345) and 0x7fffffff
            val t = i.toDouble() / LiveSound.RATE
            ((0.2 * sin(2 * PI * 220 * t) + 0.1 * sin(2 * PI * (300 + i / 200.0) * t)) * (1 + sin(2 * PI * 3 * t)) / 2 + 0.05 * (v.toDouble() / 0x7fffffff - 0.5)).toFloat()
        }
    }

    @Test
    fun `a sound is described as in the script that trained the model`() = StationEar.Session(models).use { session ->
        val whole = sound(8)
        val all = (0..3).map { session.describe(whole.copyOfRange(it * LiveSound.RATE, (it + 5) * LiveSound.RATE)) }
        fun check(expected: List<Double>, given: FloatArray) = expected.forEachIndexed { i, e -> assertTrue(abs(e - given[i]) < 0.05, "$i: $e, ${given[i]}") }
        check(listOf(-0.5838, -0.3036, -0.5314, 2.4669, -1.0126, -0.0848), all[0])
        check(listOf(-0.4658, -0.2489, -0.5389, 2.5588, -0.4139, 0.0957), all[3])
        val judge = StationEar.Judge()
        all.forEach { assertFalse(judge.hear(it)) }
    }

    @Test
    fun `the sound is taken by steps of a second, and starts again after a hole`() {
        val seconds = StationEar.Seconds()
        val piece = FloatArray(LiveSound.RATE / 2) { 1f }
        for (i in 0 until 10) { assertNull(seconds.next()); assertFalse(seconds.add(1, 1_000 + i * 500.0, piece)) }
        assertEquals(6_000.0, seconds.endMs)
        assertTrue(seconds.next()!!.all { it == 1f })
        assertNull(seconds.next())
        assertFalse(seconds.add(1, 6_000.0, piece))
        assertTrue(seconds.add(1, 9_000.0, piece))
        assertTrue(seconds.add(2, 9_500.0, piece))
        assertEquals(14_500.0, seconds.endMs)
    }

    /** Prints what is heard in the recordings of a folder: raw sound, 32-bit floats at 16 kHz. */
    @Test
    fun `recorded stations`() {
        val folder = System.getenv("ECHO_RECORDED")
        assumeTrue(folder != null, "ECHO_RECORDED not set")
        for (file in File(folder!!).listFiles()!!.filter { it.extension == "f32" }.sorted()) {
            val floats = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().let { b -> FloatArray(b.remaining()).also { b.get(it) } }
            val size = LiveSound.RATE / 4
            val live = object : LiveSound {
                override fun listen(source: EngineSource): Flow<LivePiece> =
                    (0 until floats.size / size).asSequence().map { LivePiece(1, it * 250.0, floats.copyOfRange(it * size, (it + 1) * size)) }.asFlow()
            }
            val start = System.nanoTime()
            val changes: List<HeardAdverts> = runBlocking { StationEar(live, models).listen(EngineSource("")).toList() }
            println("${file.name} ${floats.size / LiveSound.RATE} s in ${(System.nanoTime() - start) / 1_000_000} ms: " + changes.joinToString { "${if (it.areAdverts) "+" else "-"}${(it.atMs / 1000).toInt()}" })
        }
    }
}
