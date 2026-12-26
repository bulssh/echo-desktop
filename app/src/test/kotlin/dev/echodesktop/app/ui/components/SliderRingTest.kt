package dev.echodesktop.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The outline of a slider is for the keyboard: a click must not leave one behind. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SliderRingTest {
    private var changed = 0f
    private var frame = 0L
    private val scene = ImageComposeScene(SIDE, SIDE, Density(1f)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // The slider itself draws nothing here: whatever shows is the outline.
            Box(Modifier.sliderKeys(0.5f, 0f..1f, 0.05f, { changed = it }).size(80.dp, 20.dp))
        }
    }

    private fun picture(): ByteArray {
        repeat(3) { scene.render(frame++ * FRAME_NANOS) }
        return scene.render(frame++ * FRAME_NANOS).encodeToData()!!.bytes
    }

    private fun press(key: Key) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
    }

    private fun click() {
        scene.sendPointerEvent(PointerEventType.Press, CENTRE, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary)
        scene.sendPointerEvent(PointerEventType.Release, CENTRE, buttons = PointerButtons(), button = PointerButton.Primary)
    }

    @Test
    fun `a click leaves no outline, and the arrows still work`() {
        try {
            val plain = picture()
            click()
            assertContentEquals(plain, picture(), "after a click")
            press(Key.DirectionRight)
            assertEquals(0.55f, changed, 0.001f)
            assertContentEquals(plain, picture(), "after an arrow")
        } finally {
            scene.close()
        }
    }

    @Test
    fun `Tab shows the outline until the next click`() {
        try {
            val plain = picture()
            press(Key.Tab)
            assertFalse(plain.contentEquals(picture()), "reached with Tab")
            click()
            assertContentEquals(plain, picture(), "clicked")
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val SIDE = 100
        const val FRAME_NANOS = 16_000_000L
        val CENTRE = Offset(SIDE / 2f, SIDE / 2f)
    }
}
