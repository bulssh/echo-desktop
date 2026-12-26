package dev.echodesktop.app.ui.components

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaylistCoversTest {
    /** Rows of 48 pixels, as they are read from a cover. */
    private fun picture(colour: (x: Int, y: Int) -> Int) = IntArray(48 * 48) { colour(it % 48, it / 48) }

    @Test
    fun `a plain colour with a name on it is replaced`() {
        assertTrue(PlaylistCovers.isPlain(picture { _, _ -> 0xE066E0 }))
        assertTrue(PlaylistCovers.isPlain(picture { x, y -> if (x in 3..20 && y in 38..44) 0x000000 else 0xE066E0 + (x + y) % 3 }))
    }

    @Test
    fun `a real picture stays`() {
        assertFalse(PlaylistCovers.isPlain(picture { x, y -> (x * 5 shl 16) or (y * 5 shl 8) or 0x40 }))
        assertFalse(PlaylistCovers.isPlain(picture { x, y -> if (x in 12..35 && y in 12..35) 0x203040 else 0xFFFFFF }))
    }

    @Test
    fun `the liked tracks keep their own picture`() {
        assertTrue(PlaylistCovers.isFavourites("Coups de cœur"))
        assertTrue(PlaylistCovers.isFavourites("Loved Tracks"))
        assertFalse(PlaylistCovers.isFavourites("Rock"))
    }
}
