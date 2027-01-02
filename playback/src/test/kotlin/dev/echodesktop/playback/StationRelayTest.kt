package dev.echodesktop.playback

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.echodesktop.core.playback.AdSign
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import kotlin.concurrent.thread
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class StationRelayTest {
    private fun block(text: String): ByteArray {
        val bytes = text.toByteArray()
        val size = (bytes.size + 15) / 16
        return byteArrayOf(size.toByte()) + bytes.copyOf(size * 16)
    }

    private fun station(every: Int, texts: List<String>): ByteArray = ByteArrayOutputStream().apply {
        texts.forEachIndexed { i, text -> write(ByteArray(every) { (it * 7 + i).toByte() }); write(block(text)) }
    }.toByteArray()

    /** The sound and the titles, as a player takes them apart. */
    private fun read(stream: ByteArray, every: Int): Pair<ByteArray, List<String>> {
        val input = ByteArrayInputStream(stream)
        val sound = ByteArrayOutputStream()
        val texts = mutableListOf<String>()
        while (true) {
            val piece = input.readNBytes(every)
            sound.write(piece)
            val size = input.read()
            if (size < 0) return sound.toByteArray() to texts
            texts += String(input.readNBytes(size * 16)).trimEnd('\u0000')
        }
    }

    @Test
    fun `only the texts that announce an advert are changed`() {
        val ad = "StreamTitle='';StreamUrl='';adw_ad='true';durationMilliseconds='30511';adId='0';insertionType='preroll';"
        val sent = station(1_000, listOf(ad, "", ad, ad.replace("30511", "15024"), "StreamTitle='Zoé - Déjà vu';StreamUrl='';", "", ad))
        val got = ByteArrayOutputStream()
        StationRelay(ByteArrayInputStream(sent), 1_000).use { relay ->
            val buffer = ByteArray(337)
            while (true) { val n = relay.read(buffer); if (n < 0) break; got.write(buffer, 0, n) }
        }
        val (sound, texts) = read(got.toByteArray(), 1_000)
        assertContentEquals(read(sent, 1_000).first, sound)
        fun marked(ms: Long, count: Int) = "StreamTitle='${AdSign.mark(AdSign(ms), count)}';"
        // The same text sent again is the same advert.
        assertEquals(listOf(marked(30_511, 1), "", marked(30_511, 1), marked(15_024, 2), "StreamTitle='Zoé - Déjà vu';StreamUrl='';", "", marked(30_511, 3)), texts)
    }

    @Test
    fun `a stream cut in a text ends there`() {
        val sent = station(100, listOf("StreamTitle='AD';"))
        assertEquals(100, StationRelay(ByteArrayInputStream(sent.copyOf(sent.size - 3)), 100).readBytes().size)
    }

    @Test
    fun `a list of addresses is left to the player`() = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
        thread(isDaemon = true) {
            server.accept().use { socket ->
                socket.getInputStream().bufferedReader().let { head -> generateSequence { head.readLine()?.takeIf { it.isNotEmpty() } }.count() }
                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nContent-Length: 7\r\n\r\n#EXTM3U".toByteArray())
            }
        }
        StreamProxy().use { proxy ->
            val url = "http://127.0.0.1:${server.localPort}/radio"
            val answer = URI(proxy.register(NetworkRequest(url))).toURL().openConnection() as HttpURLConnection
            answer.instanceFollowRedirects = false
            assertEquals(302, answer.responseCode)
            assertEquals(url, answer.getHeaderField("Location"))
        }
    }
}
