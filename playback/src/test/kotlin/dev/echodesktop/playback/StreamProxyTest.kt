package dev.echodesktop.playback

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Streamable
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StreamProxyTest {
    private val data = ByteArray(1000) { it.toByte() }
    private val provider = Streamable.InputProvider { position, length ->
        val end = if (length > 0) position + length else data.size.toLong()
        data.copyOfRange(position.toInt(), end.toInt()).inputStream() to data.size.toLong()
    }

    private fun get(url: String, range: String? = null, method: String = "GET"): Pair<Int, ByteArray> {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = method
        range?.let { conn.setRequestProperty("Range", it) }
        val code = conn.responseCode
        val body = if (code < 400) conn.inputStream.use { it.readBytes() } else ByteArray(0)
        return code to body
    }

    @Test
    fun `serves raw streams with ranges`() = StreamProxy().use { proxy ->
        val url = proxy.register(provider)
        assertEquals(200 to data.toList(), get(url).let { it.first to it.second.toList() })
        val (code, partial) = get(url, "bytes=100-199")
        assertEquals(206, code)
        assertEquals(data.copyOfRange(100, 200).toList(), partial.toList())
        assertEquals(data.copyOfRange(990, 1000).toList(), get(url, "bytes=990-").second.toList())
    }

    @Test
    fun `unknown tokens and other methods are refused`() = StreamProxy().use { proxy ->
        proxy.register(provider)
        assertEquals(404, get("http://127.0.0.1:${proxy.port}/deadbeef").first)
        assertEquals(405, get(proxy.register(provider), method = "DELETE").first)
    }

    @Test
    fun `forwards custom headers to upstream`() {
        MockWebServer().use { upstream ->
            upstream.enqueue(MockResponse.Builder().body("audio").build())
            upstream.start()
            StreamProxy().use { proxy ->
                val url = proxy.register(NetworkRequest(upstream.url("/song").toString(), mapOf("X-Token" to "secret")))
                assertEquals("audio", get(url).second.decodeToString())
                assertEquals("secret", upstream.takeRequest().headers["X-Token"])
            }
        }
    }

    @Test
    fun `range parser rejects malformed values`() {
        assertEquals(StreamProxy.Range(5, null), StreamProxy.Range.parse("bytes=5-"))
        assertEquals(StreamProxy.Range(5, 9), StreamProxy.Range.parse("bytes=5-9"))
        listOf("bytes=9-5", "bytes=-5", "items=1-2", "bytes=1-2,3-4", "bytes=99999999999999999999-").forEach {
            assertNull(StreamProxy.Range.parse(it), it)
        }
    }
}
