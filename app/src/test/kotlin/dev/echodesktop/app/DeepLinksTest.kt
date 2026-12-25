package dev.echodesktop.app

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Track
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeepLinksTest {
    @Test
    fun `parses extension and item links`() {
        assertEquals(LaunchRequest.OpenExtension("deezer"), DeepLinks.parseLink("echotube://music/deezer"))
        val item = DeepLinks.parseLink("echotube://music/deezer/album/123?title=Best%20Of") as LaunchRequest.OpenItem
        assertEquals("deezer", item.extensionId)
        assertEquals(Album("123", "Best Of"), item.item)
        val track = DeepLinks.parseLink("echotube://music/x/track/a%2Fb") as LaunchRequest.OpenItem
        assertIs<Track>(track.item)
        assertEquals("a/b", track.item.id)
    }

    @Test
    fun `rejects malformed or hostile links`() {
        listOf(
            "http://music/deezer", "echo://music/youtube", "echotube://other/x", "echotube://music/../../etc", "echotube://music/a b",
            "echotube://music/x/unknown/1", "echotube://music/x/track/", "echotube:" + "a".repeat(5000), "echotube://music/x/track/%zz",
        ).forEach { assertNull(DeepLinks.parseLink(it), it) }
    }

    @Test
    fun `random input never throws`() {
        val r = Random(42)
        repeat(20_000) {
            val s = "echotube://" + String(CharArray(r.nextInt(0, 80)) { (r.nextInt(32, 0x2FF)).toChar() })
            DeepLinks.parse(listOf(s))
        }
    }

    @Test
    fun `files are classified`(@TempDir dir: File) {
        val eapk = File(dir, "x.eapk").apply { writeText("x") }
        val mp3 = File(dir, "é 😀.mp3").apply { writeText("x") }
        val txt = File(dir, "a.txt").apply { writeText("x") }
        val result = DeepLinks.parse(listOf(eapk.path, mp3.path, txt.path, File(dir, "missing.mp3").path))
        assertEquals(listOf<LaunchRequest>(LaunchRequest.PlayFiles(listOf(mp3.canonicalFile))), result)
        assertEquals(listOf(LaunchRequest.Focus), DeepLinks.parse(emptyList()))
    }

    @Test
    fun `second instance forwards its arguments`(@TempDir dir: File) {
        val first = SingleInstance(dir)
        assertTrue(first.tryAcquire())
        val received = java.util.concurrent.LinkedBlockingQueue<List<String>>()
        first.listen { received.put(it) }
        val second = SingleInstance(dir)
        // Locks are per process on some systems: only check forwarding here.
        assertTrue(second.forward(listOf("echotube://music/x")))
        assertEquals(listOf("echotube://music/x"), received.poll(5, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(second.forward(emptyList()))
        assertEquals(listOf(SingleInstance.FOCUS), received.poll(5, java.util.concurrent.TimeUnit.SECONDS))
        first.close()
    }
}
