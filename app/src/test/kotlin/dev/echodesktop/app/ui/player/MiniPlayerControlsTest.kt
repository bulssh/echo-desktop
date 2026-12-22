@file:Suppress("DEPRECATION")

package dev.echodesktop.app.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import dev.echodesktop.app.ui.components.onDoubleClick
import org.junit.jupiter.api.Test
import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class MiniPlayerControlsTest {
    private fun scene(w: Int, h: Int, content: @Composable () -> Unit, block: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(w, h, Density(1f), content = content)
        try {
            scene.render(0)
            scene.block()
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.mouse(type: PointerEventType, at: Offset, time: Long, pressed: Boolean) {
        sendPointerEvent(type, at, timeMillis = time, buttons = PointerButtons(isPrimaryPressed = pressed), button = PointerButton.Primary)
        render(time * 1_000_000)
    }

    private fun ImageComposeScene.click(at: Offset, time: Long) {
        mouse(PointerEventType.Press, at, time, true)
        mouse(PointerEventType.Release, at, time + 20, false)
    }

    @Test
    fun `only two quick clicks at the same place count as a double-click`() {
        var opened = 0
        scene(100, 100, { Box(Modifier.fillMaxSize().onDoubleClick { opened++ }) }) {
            click(Offset(20f, 20f), 1_000)
            assertEquals(0, opened)
            click(Offset(20f, 20f), 3_000) // too late
            click(Offset(80f, 80f), 3_100) // elsewhere
            assertEquals(0, opened)
            click(Offset(81f, 80f), 3_200)
            assertEquals(1, opened)
            click(Offset(81f, 80f), 3_300) // third click: a new first one
            assertEquals(1, opened)
        }
    }

    @Test
    fun `the vertical slider goes from 0 at the bottom to 100 at the top`() {
        var volume by mutableIntStateOf(50)
        scene(44, 168, { VolumePanel(volume, { volume = it }, Modifier.fillMaxSize()) }) {
            mouse(PointerEventType.Press, Offset(22f, 80f), 1_000, true)
            assertTrue(volume in 30..70, "$volume")
            mouse(PointerEventType.Move, Offset(22f, 5f), 1_050, true)
            assertEquals(100, volume)
            mouse(PointerEventType.Move, Offset(22f, 160f), 1_100, true)
            assertEquals(0, volume)
            mouse(PointerEventType.Release, Offset(22f, 160f), 1_150, false)
        }
    }

    @Test
    fun `the pop-up opens above the button and stays on the screen`() {
        val screen = Rectangle(0, 0, 1920, 1080)
        val size = Dimension(44, 168)
        assertEquals(Point(1692, 826), popupLocation(screen, Rectangle(1700, 1000, 28, 28), size))
        // No room above: below the button. Against the edge: moved inside.
        assertEquals(Point(1876, 84), popupLocation(screen, Rectangle(1900, 50, 28, 28), size))
    }

    @Test
    fun `the wheel moves the volume by five and stops at the ends`() {
        assertEquals(55, wheelVolume(50, -1f))
        assertEquals(0, wheelVolume(3, 1f))
        assertEquals(100, wheelVolume(98, -1f))
    }
}
