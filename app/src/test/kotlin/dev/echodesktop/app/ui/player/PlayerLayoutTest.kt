package dev.echodesktop.app.ui.player

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerLayoutTest {
    @Test
    fun `wide windows put the lyrics beside a large cover`() {
        val layout = playerLayout(1280.dp, 800.dp)
        assertTrue(layout.columns && layout.stacked)
        assertTrue(layout.cover in 300.dp..400.dp)
    }

    @Test
    fun `low windows keep a small cover so that the controls stay in view`() {
        val layout = playerLayout(1024.dp, 300.dp)
        assertTrue(layout.columns)
        assertFalse(layout.stacked)
        assertEquals(48.dp, layout.cover)
    }

    @Test
    fun `narrow windows use one column`() {
        val layout = playerLayout(480.dp, 800.dp)
        assertFalse(layout.columns || layout.stacked)
        assertEquals(72.dp, layout.cover)
    }

    @Test
    fun `the cover always leaves room for the names and the controls`() {
        for (width in 860..3440 step 60) for (height in 300..1440 step 20) {
            val layout = playerLayout(width.dp, height.dp)
            if (layout.stacked) assertTrue(layout.cover + 250.dp <= height.dp, "$width x $height")
        }
    }

    @Test
    fun `pale covers are darkened, dark ones are left alone`() {
        assertEquals(0f, extraShade(0.1f))
        assertTrue(extraShade(0.9f) > extraShade(0.5f))
        assertTrue(extraShade(1f) <= 0.32f)
    }

    @Test
    fun `lyrics of the full player fade with distance and are never blurred`() {
        val next = openLineLook(1, focus = true)
        val far = openLineLook(5, focus = true)
        assertEquals(1f, openLineLook(0, focus = true).alpha)
        assertTrue(next.alpha > far.alpha && far.alpha >= 0.1f)
        assertTrue(openLineLook(-1, focus = true).alpha < next.alpha)
        assertEquals(0f, far.blurDp)
        assertEquals(0.6f, openLineLook(5, focus = false).alpha)
    }
}
