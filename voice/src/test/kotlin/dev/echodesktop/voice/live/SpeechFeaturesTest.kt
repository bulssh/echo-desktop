package dev.echodesktop.voice.live

import org.junit.jupiter.api.Test
import kotlin.math.sin
import kotlin.test.assertEquals

class SpeechFeaturesTest {
    /** The figures come from the library that the models were taught with (kaldi-native-fbank). */
    @Test
    fun `the bands are those that the models know, however the sound is cut`() {
        val sound = FloatArray(4000) { (0.3 * sin(it * 0.1) + 0.1 * sin(it * it * 1e-5)).toFloat() }
        val expected = mapOf(0 to listOf(-4.9126, -3.7040, -2.9515, -4.7891, -9.8009), 1 to listOf(-4.3473, -5.2483, -13.2204, -15.9424, -15.9424), 10 to listOf(-4.1729, -2.1581, -13.1705, -15.9424, -15.9424))
        for (size in listOf(1000, 777, 4000)) {
            val rows = ArrayList<FloatArray>()
            val features = SpeechFeatures()
            for (i in sound.indices step size) features.add(sound.copyOfRange(i, minOf(i + size, sound.size))) { rows += it.clone() }
            assertEquals(24, rows.size)
            for ((row, values) in expected) listOf(0, 1, 20, 40, 79).forEachIndexed { i, band -> assertEquals(values[i], rows[row][band].toDouble(), 0.001) }
        }
    }
}
