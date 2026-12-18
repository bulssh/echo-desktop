package dev.echodesktop.core.monitor

import dev.echodesktop.core.energy.EnergyReason
import dev.echodesktop.core.energy.EnergySetting
import dev.echodesktop.core.energy.decideEnergy
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetricsTest {
    @Test
    fun `history keeps the newest values in order`() {
        val h = History(3)
        assertNull(h.last())
        h.push(1f); h.push(2f)
        assertContentEquals(floatArrayOf(1f, 2f), h.snapshot())
        h.push(3f); h.push(4f); h.push(Float.NaN)
        assertContentEquals(floatArrayOf(3f, 4f, 0f), h.snapshot())
        assertEquals(0f, h.last())
        assertEquals(4f, h.max())
    }

    @Test
    fun `cpu share of the machine and of one core`() {
        val s = CpuShare.between(0, 500_000_000, 1_000_000_000, 8)
        assertEquals(0.5f, s.ofOneCore)
        assertEquals(0.0625f, s.ofMachine)
        assertEquals(CpuShare.ZERO, CpuShare.between(10, 5, 1_000, 4))
        assertEquals(CpuShare.ZERO, CpuShare.between(0, 5, 0, 4))
        assertEquals(1f, CpuShare.between(0, 10_000, 1_000, 2).ofMachine)
    }

    @Test
    fun `system busy share from idle kernel user times`() {
        assertEquals(0.25f, systemBusyShare(longArrayOf(0, 0, 0), longArrayOf(75, 80, 20)))
        assertNull(systemBusyShare(longArrayOf(0, 0, 0), longArrayOf(0, 0, 0)))
    }

    @Test
    fun `rates ignore resets`() {
        assertEquals(2048, ratePerSecond(0, 1024, 500_000_000))
        assertEquals(0, ratePerSecond(5000, 10, 1_000_000_000))
    }

    @Test
    fun `sizes and percentages`() {
        val fr = Locale.FRANCE
        assertEquals("512 o", formatBytes(512, fr))
        assertEquals("1,50 Ko", formatBytes(1536, fr))
        assertEquals("41,3 Mo", formatBytes((41.3 * 1024 * 1024).toLong(), fr))
        assertEquals("412 Mo", formatBytes(412L * 1024 * 1024, fr))
        assertEquals("1.25 GB", formatBytes((1.25 * 1024 * 1024 * 1024).toLong(), Locale.US))
        assertEquals("3,4 %", formatPercent(0.034f, fr))
        assertEquals("27 %", formatPercent(0.27f, fr))
        assertEquals("3 min 05 s", formatDuration(185_000))
        assertEquals("2 h 07 min", formatDuration((2 * 3600 + 7 * 60) * 1000L))
    }

    @Test
    fun `traffic only grows`() {
        val before = Traffic.receivedBytes
        Traffic.addReceived(100); Traffic.addReceived(-5)
        assertEquals(before + 100, Traffic.receivedBytes)
        val sent = Traffic.sentBytes
        Traffic.addSent(40); Traffic.addSent(0)
        assertEquals(sent + 40, Traffic.sentBytes)
    }

    @Test
    fun `energy saver decision`() {
        assertFalse(decideEnergy(EnergySetting.Off, onBattery = true, windowsSaver = true).active)
        assertTrue(decideEnergy(EnergySetting.On, onBattery = false, windowsSaver = false).active)
        assertEquals(EnergyReason.OnBattery, decideEnergy(EnergySetting.Auto, true, false).reason)
        assertEquals(EnergyReason.WindowsSaver, decideEnergy(EnergySetting.Auto, false, true).reason)
        assertFalse(decideEnergy(EnergySetting.Auto, null, null).active)
        assertEquals(EnergySetting.Off, EnergySetting.from("nonsense"))
        assertEquals(EnergySetting.Auto, EnergySetting.from("auto"))
    }
}
