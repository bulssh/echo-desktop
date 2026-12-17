package dev.echodesktop.core.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class ClosestQualityTest {
    private val offered = listOf(128, 320, 1411)

    @Test
    fun `exact match is picked`() = assertEquals(320, closestQuality(offered, 320) { it })

    @Test
    fun `best one below the target when the exact one is missing`() = assertEquals(320, closestQuality(offered, 1000) { it })

    @Test
    fun `lowest one when every quality is above the target`() = assertEquals(128, closestQuality(offered, 64) { it })
}
