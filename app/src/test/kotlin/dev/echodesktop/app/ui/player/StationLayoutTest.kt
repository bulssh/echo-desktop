package dev.echodesktop.app.ui.player

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class StationLayoutTest {
    @Test
    fun `the last tile fills the row, or has one to itself`() {
        assertEquals(2, lastSpan(7, 3))
        assertEquals(1, lastSpan(8, 3))
        assertEquals(3, lastSpan(9, 3))
        assertEquals(1, lastSpan(4, 1))
    }

    @Test
    fun `the columns follow the width of the panel`() {
        assertEquals(1, columnsFor(100.dp))
        assertEquals(2, columnsFor(320.dp))
        assertEquals(3, columnsFor(597.dp))
    }

    @Test
    fun `the minutes left are rounded up`() {
        assertEquals(45, minutesLeft(45 * 60_000L))
        assertEquals(45, minutesLeft(44 * 60_000L + 1))
        assertEquals(1, minutesLeft(1))
        assertEquals(0, minutesLeft(0))
    }
}
