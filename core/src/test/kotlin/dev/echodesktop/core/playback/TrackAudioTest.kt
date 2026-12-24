package dev.echodesktop.core.playback

import dev.echodesktop.core.settings.KeyValueStore
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrackAudioTest {
    @TempDir lateinit var dir: File

    @Test
    fun `each track keeps its own settings, after a restart too`() {
        val slow = TrackAudio(0.75, true, 6)
        val path = "C:\\Music\\" + "long/".repeat(200) + "été.flac"
        TrackAudioStore(KeyValueStore(File(dir, "t.json")))["offline", path] = slow
        val again = TrackAudioStore(KeyValueStore(File(dir, "t.json")))
        assertEquals(slow, again["offline", path])
        assertNull(again["other", path])
        again["offline", path] = null
        assertNull(again["offline", path])
    }

    @Test
    fun `only speed, pitch and bass replace the general settings`() {
        val general = AudioEffects(speed = 1.5, bassBoostDb = 3, skipSilence = true, equalizerEnabled = true)
        assertEquals(general.copy(speed = 1.0, pitchWithSpeed = true, bassBoostDb = 0), TrackAudio(1.0, true, 0).over(general))
    }

    @Test
    fun `damaged settings are ignored`() {
        listOf("", "1.0;true", "NaN;true;0", "900;true;0", "1.0;yes;0", "1.0;true;99").forEach { assertNull(TrackAudio.decode(it), it) }
    }
}
