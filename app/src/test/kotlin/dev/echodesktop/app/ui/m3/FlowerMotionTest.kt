package dev.echodesktop.app.ui.m3

import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FlowerMotionTest {
    private fun times(end: Float) = generateSequence(0f) { it + 0.01f }.takeWhile { it < end }

    private fun assertAtRest(pose: FlowerPose) {
        assertTrue(pose.waves.isEmpty())
        assertEquals(FlowerPose.FULL, pose.radius, 0.005f)
        assertEquals(1f, pose.opening, 0.005f)
        assertEquals(0f, pose.degrees, 0.5f)
        assertEquals(1f, pose.sign, 0.005f)
    }

    @Test
    fun `the launch and the click end on the logo at rest`() {
        assertAtRest(FlowerMotion.launch(FlowerMotion.LAUNCH_S))
        assertAtRest(FlowerMotion.click(FlowerMotion.CLICK_S))
    }

    @Test
    fun `the click starts from the logo at rest`() = assertAtRest(FlowerMotion.click(0f))

    @Test
    fun `the point becomes two waves, then one that comes back, then the flower`() {
        assertEquals(0, FlowerMotion.launch(0.3f).waves.size)
        assertEquals(1, FlowerMotion.launch(0.5f).waves.size)
        assertEquals(2, FlowerMotion.launch(0.8f).waves.size)
        assertEquals(1, FlowerMotion.launch(1.5f).waves.size)
        assertEquals(0, FlowerMotion.launch(2f).waves.size)
        assertTrue(times(1.7f).filter { it > 0.4f }.all { FlowerMotion.launch(it).radius == 0f })
    }

    @Test
    fun `something is drawn at every moment, without a jump of the flower`() {
        for (move in listOf(FlowerMotion::launch to FlowerMotion.LAUNCH_S, FlowerMotion::click to FlowerMotion.CLICK_S)) {
            for (t in times(move.second).drop(1)) {
                val pose = move.first(t)
                assertTrue(pose.radius > 0f || pose.waves.isNotEmpty(), "empty at $t")
                assertTrue(pose.radius < 1.1f && pose.sign < 1.3f, "too large at $t")
            }
        }
        val radii = times(FlowerMotion.LAUNCH_S).filter { it > 1.9f }.map { FlowerMotion.launch(it).radius }.toList()
        assertTrue(radii.zipWithNext().all { (a, b) -> abs(b - a) < 0.1f })
    }

    @Test
    fun `the start-up picture begins with the whole point, opens in less than a second, then does it again`() {
        assertEquals(FlowerMotion.POINT_AT_BURST, FlowerMotion.startUp(0f).radius, 0.01f)
        assertAtRest(FlowerMotion.startUp(0.75f))
        assertAtRest(FlowerMotion.startUp(1.4f))
        assertTrue(times(5f).any { it > 1.8f && FlowerMotion.startUp(it).waves.isNotEmpty() })
        assertTrue(times(6f).all { FlowerMotion.startUp(it).let { pose -> pose.radius > 0f || pose.waves.isNotEmpty() } })
    }

    @Test
    fun `under the pointer it leans to both sides, less and less, and stops straight`() {
        val lean = times(FlowerMotion.SHAKE_S).map { FlowerMotion.shake(it).degrees }.toList()
        assertTrue(lean.max() > 8f && lean.min() < -5f)
        assertTrue(lean.takeLast(20).all { abs(it) < 2f })
        assertEquals(0f, FlowerMotion.shake(FlowerMotion.SHAKE_S).degrees)
        assertEquals(0f, FlowerMotion.shake(0f).shift)
    }
}
