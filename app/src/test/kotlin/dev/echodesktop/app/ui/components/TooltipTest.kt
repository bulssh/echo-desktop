package dev.echodesktop.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class TooltipTest {
    @Test
    fun `the text appears when the mouse rests on the button and goes away with it`() {
        var frame = 0L
        val scene = ImageComposeScene(SIDE, SIDE, Density(1f)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Tooltip("Repeat") { Box(Modifier.size(32.dp)) } }
        }
        fun picture(): ByteArray {
            repeat(3) { scene.render(frame++ * FRAME_NANOS) }
            return scene.render(frame++ * FRAME_NANOS).encodeToData()!!.bytes
        }
        try {
            val empty = picture()
            scene.sendPointerEvent(PointerEventType.Enter, CENTRE, timeMillis = 1_000)
            scene.sendPointerEvent(PointerEventType.Move, CENTRE, timeMillis = 1_010)
            assertContentEquals(empty, picture(), "nothing is shown right away")
            val deadline = System.nanoTime() + 5_000_000_000
            while (picture().contentEquals(empty) && System.nanoTime() < deadline) Thread.sleep(50)
            assertTrue(!picture().contentEquals(empty), "the tooltip is drawn")
            scene.sendPointerEvent(PointerEventType.Move, Offset(2f, SIDE - 2f), timeMillis = 8_000)
            assertContentEquals(empty, picture(), "the tooltip is gone")
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val SIDE = 200
        const val FRAME_NANOS = 16_000_000L
        val CENTRE = Offset(SIDE / 2f, SIDE / 2f)
    }
}
