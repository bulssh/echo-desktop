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
        conn.readTimeout = 15_000 // A hang fails the test instead of blocking the build.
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

    @Test
    fun `a stream cut mid-way is resumed with a range request`() {
        val song = ByteArray(300 * 1024) { (it % 251).toByte() }
        MockWebServer().use { upstream ->
            var calls = 0
            upstream.dispatcher = object : mockwebserver3.Dispatcher() {
                override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                    calls++
                    val start = request.headers["Range"]?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
                    val slice = song.copyOfRange(start, song.size)
                    return MockResponse.Builder()
                        .code(if (start > 0) 206 else 200)
                        .addHeader("Accept-Ranges", "bytes")
                        .apply { if (start > 0) addHeader("Content-Range", "bytes $start-${song.size - 1}/${song.size}") }
                        .body(okio.Buffer().write(slice))
                        // The first answer is cut part-way through.
                        .apply { if (calls == 1) throttleBody(64 * 1024, 50, java.util.concurrent.TimeUnit.MILLISECONDS).onResponseBody(mockwebserver3.SocketEffect.CloseSocket()) }
                        .build()
                }
            }
            upstream.start()
            StreamProxy().use { proxy ->
                val (code, body) = get(proxy.register(NetworkRequest(upstream.url("/song").toString())))
                assertEquals(200, code)
                assertEquals(song.size, body.size)
                assert(body.contentEquals(song)) { "resumed data differs" }
                assert(calls >= 2) { "no resume request" }
            }
        }
    }

    @Test
    fun `a cut that cannot be resumed ends the response instead of hanging`() {
        MockWebServer().use { upstream ->
            upstream.enqueue(
                MockResponse.Builder()
                    .body(okio.Buffer().write(ByteArray(256 * 1024)))
                    .onResponseBody(mockwebserver3.SocketEffect.CloseSocket())
                    .build(),
            )
            upstream.enqueue(MockResponse.Builder().body("after").build())
            upstream.start()
            StreamProxy().use { proxy ->
                val started = System.nanoTime()
                val first = runCatching { get(proxy.register(NetworkRequest(upstream.url("/cut").toString()))) }
                assert(System.nanoTime() - started < 10_000_000_000L) { "the client waited too long" }
                first.onSuccess { assert(it.second.size < 256 * 1024) }
                // The proxy keeps serving the next stream.
                assertEquals("after", get(proxy.register(NetworkRequest(upstream.url("/ok").toString()))).second.decodeToString())
            }
        }
    }

    @Test
    fun `an unreachable upstream gives an error status`() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        StreamProxy().use { proxy ->
            val code = runCatching { get(proxy.register(NetworkRequest("http://127.0.0.1:$port/x"))).first }.getOrDefault(502)
            assert(code >= 400) { "status $code" }
        }
    }

    @Test
    fun `garbage requests do not break the proxy`() = StreamProxy().use { proxy ->
        val random = java.util.Random(42)
        val samples = listOf(
            "", "\r\n\r\n", "GET\r\n\r\n", "GET / HTTP/9\r\n\r\n", "GET /../../etc HTTP/1.1\r\n\r\n",
            "GET /${"a".repeat(20_000)} HTTP/1.1\r\n\r\n", "GET / HTTP/1.1\r\nRange: bytes=-5\r\n\r\n",
        )
        repeat(300) { i ->
            java.net.Socket("127.0.0.1", proxy.port).use { socket ->
                socket.soTimeout = 5_000
                val payload = if (i < samples.size) samples[i].toByteArray() else ByteArray(random.nextInt(4096)).also(random::nextBytes)
                runCatching {
                    socket.getOutputStream().write(payload)
                    socket.shutdownOutput()
                    socket.getInputStream().readBytes()
                }
            }
        }
        // Still serving real requests.
        assertEquals(200, get(proxy.register(provider)).first)
    }
}
