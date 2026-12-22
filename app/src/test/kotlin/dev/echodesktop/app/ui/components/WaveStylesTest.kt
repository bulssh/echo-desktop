package dev.echodesktop.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.Bitmap
import org.junit.jupiter.api.Test
import kotlin.math.sin
import kotlin.test.assertTrue

/** Renders every visualizer shape off screen (Skia), as the app does. */
class WaveStylesTest {
    private val wave = FloatArray(60) { (0.5f + 0.45f * sin(it * 0.4f)).coerceIn(0f, 1f) }

    private var look by mutableStateOf(WaveLook())
    private var data by mutableStateOf(wave)

    private fun withScene(block: (paint: () -> Int) -> Unit) {
        val scene = ImageComposeScene(240, 48, Density(1f)) {
            val paths = remember { Array(3) { Path() } }
            Canvas(Modifier.fillMaxSize()) { drawWave(look, data, Color.Yellow, 7, paths) }
        }
        try {
            block {
                Snapshot.sendApplyNotifications()
                val image = scene.render()
                val bitmap = Bitmap.makeFromImage(image)
                var n = 0
                for (x in 0 until bitmap.width) for (y in 0 until bitmap.height) if ((bitmap.getColor(x, y) ushr 24) > 12) n++
                n
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun `every style draws something in every palette`() = withScene { painted ->
        for (style in WaveStyle.entries) for (colors in WaveColors.entries) {
            look = WaveLook(style, colors)
            val n = painted()
            assertTrue(n > 40, "$style / $colors painted only $n pixels")
        }
    }

    @Test
    fun `silence and tiny inputs never throw`() = withScene { painted ->
        for (style in WaveStyle.entries) {
            look = WaveLook(style)
            for (d in listOf(FloatArray(60), FloatArray(2) { 1f }, FloatArray(1))) {
                data = d
                painted()
            }
        }
    }
}
