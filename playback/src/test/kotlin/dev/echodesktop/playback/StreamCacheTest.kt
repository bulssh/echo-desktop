package dev.echodesktop.playback

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Streamable
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamCacheTest {
    @TempDir lateinit var dir: File
    private val song = Random(7).nextBytes(3_500_000)
    private val asked = CopyOnWriteArrayList<String?>()
    private var limit = 100_000_000L
    private val cache by lazy { StreamCache(dir) { limit } }

    /** A server that gives [content] from any position, unless [ranges] is off; its first answer stops after [cutAfter] bytes. */
    private fun server(content: () -> ByteArray = { song }, ranges: Boolean = true, cutAfter: Int? = null) = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request.headers["Range"]
                val data = content()
                val start = if (ranges) request.headers["Range"]?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0 else 0
                val end = if (ranges) request.headers["Range"]?.substringAfter('-')?.toIntOrNull() ?: (data.size - 1) else data.size - 1
                val body = okio.Buffer().write(data, start, end + 1 - start)
                return MockResponse.Builder().code(if (ranges) 206 else 200).body(body)
                    .apply {
                        if (ranges) addHeader("Content-Range", "bytes $start-$end/${data.size}")
                        if (cutAfter != null && asked.size == 1) {
                            throttleBody(cutAfter.toLong(), 1, java.util.concurrent.TimeUnit.SECONDS).onResponseBody(mockwebserver3.SocketEffect.CloseSocket())
                        }
                    }.build()
            }
        }
        start()
    }

    private fun get(url: String, range: String? = null): Pair<Int, ByteArray> {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        conn.readTimeout = 15_000
        range?.let { conn.setRequestProperty("Range", it) }
        val code = conn.responseCode
        return code to if (code < 400) conn.inputStream.use { it.readBytes() } else ByteArray(0)
    }

    private fun MockWebServer.request() = NetworkRequest(url("/song").toString())

    /** As extensions do for Android: what is left from the position is given, not the size of the file. The first stream breaks after [cutAt]. */
    private fun left(cutAt: Int = Int.MAX_VALUE) = Streamable.InputProvider { position, _ ->
        asked += "$position"
        val rest = song.copyOfRange(position.toInt(), song.size).inputStream()
        val stream = if (position > 0) rest else object : java.io.FilterInputStream(rest) {
            private var given = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (given >= cutAt) throw java.io.IOException("cut")
                return super.read(b, off, minOf(len, cutAt - given)).also { given += it }
            }
        }
        stream to song.size - position
    }

    @Test
    fun `a decoded stream cut near its end goes on to the end`() {
        StreamProxy(cache = cache).use { proxy ->
            assertContentEquals(song, get(proxy.register(left(cutAt = 3_000_000), "a")).second)
            // The address changed and a piece is missing on disk: it is still the same file.
            cache.entry("a").delete()
            val (code, part) = get(proxy.register(left(), "a"), "bytes=3000000-")
            assertEquals(206, code)
            assertContentEquals(song.copyOfRange(3_000_000, song.size), part)
        }
        // A jump into the song, before and after its middle.
        cache.entry("a").delete()
        StreamProxy(cache = cache).use { proxy ->
            val url = proxy.register(left(), "a")
            get(url, "bytes=0-1000")
            for (position in listOf(1_600_000, 2_900_000)) assertContentEquals(song.copyOfRange(position, song.size), get(url, "bytes=$position-").second)
            assertContentEquals(song, get(url).second)
        }
        StreamProxy().use { proxy ->
            assertContentEquals(song.copyOfRange(3_000_000, song.size), get(proxy.register(left()), "bytes=3000000-").second)
        }
    }

    @Test
    fun `a track heard once is played again without the server`() {
        val server = server()
        StreamProxy(cache = cache).use { proxy ->
            assertContentEquals(song, get(proxy.register(server.request(), "a")).second)
            assertEquals(listOf<String?>("bytes=0-"), asked)
            server.close()
            // The address is another one: only the key counts.
            val again = proxy.register(NetworkRequest("http://127.0.0.1:1/expired"), "a")
            assertContentEquals(song, get(again).second)
            val (code, part) = get(again, "bytes=1048000-2100000")
            assertEquals(206, code)
            assertContentEquals(song.copyOfRange(1_048_000, 2_100_001), part)
            assertEquals(416, get(again, "bytes=9999999-").first)
            // A player that asks for the very end learns that there is nothing left.
            val end = URI(again).toURL().openConnection() as HttpURLConnection
            end.setRequestProperty("Range", "bytes=${song.size}-")
            assertEquals(416, end.responseCode)
            assertEquals("bytes */${song.size}", end.getHeaderField("Content-Range"))
        }
    }

    @Test
    fun `only the missing pieces are downloaded`() = server().use { server ->
        StreamProxy(cache = cache).use { proxy ->
            val url = proxy.register(server.request(), "a")
            assertContentEquals(song.copyOfRange(2_000_000, song.size), get(url, "bytes=2000000-").second)
            assertContentEquals(song, get(url).second)
            assertContentEquals(song, get(url).second)
            assertEquals(listOf<String?>("bytes=2000000-", "bytes=0-"), asked)
        }
    }

    @Test
    fun `a file has an end, a radio or a refused address has none`() {
        StreamProxy(cache = cache).use { proxy ->
            server().use { assertTrue(proxy.hasEnd(it.request())) }
            assertEquals(listOf<String?>("bytes=0-0"), asked)
            server(ranges = false).use { assertFalse(proxy.hasEnd(it.request())) }
            MockWebServer().use { refusing ->
                refusing.enqueue(MockResponse(code = 403))
                refusing.start()
                assertFalse(proxy.hasEnd(refusing.request()))
            }
            assertFalse(proxy.hasEnd(NetworkRequest("http://127.0.0.1:1/nobody")))
        }
    }

    @Test
    fun `raw streams are kept too`() {
        var opened = 0
        val provider = Streamable.InputProvider { position, _ ->
            opened++
            song.inputStream(position.toInt(), song.size - position.toInt()) to song.size.toLong()
        }
        StreamProxy(cache = cache).use { proxy ->
            repeat(2) { assertContentEquals(song, get(proxy.register(provider, "raw")).second) }
            assertEquals(1, opened)
        }
    }

    @Test
    fun `a cut is resumed and the whole track is right`() = server(cutAfter = 1_500_000).use { server ->
        StreamProxy(cache = cache).use { proxy ->
            val url = proxy.register(server.request(), "a")
            assertContentEquals(song, get(url).second)
            assertTrue(asked.size >= 2, "$asked")
            assertContentEquals(song, get(url).second)
        }
    }

    @Test
    fun `streams without a key, without ranges or with the cache off are not kept`() {
        server(ranges = false).use { server ->
            StreamProxy(cache = cache).use { proxy ->
                assertContentEquals(song, get(proxy.register(server.request(), "a")).second)
                assertContentEquals(song, get(proxy.register(server.request())).second)
                limit = 0
                assertFalse(proxy.keepsStreams)
                assertContentEquals(song, get(proxy.register(server.request(), "a")).second)
            }
        }
        assertEquals(0, cache.usedBytes())
    }

    @Test
    fun `a file changed at the source replaces the kept one`() {
        var content = song
        server(content = { content }).use { server ->
            StreamProxy(cache = cache).use { proxy ->
                val url = proxy.register(server.request(), "a")
                get(url, "bytes=0-1500000")
                content = Random(8).nextBytes(3_000_000)
                runCatching { get(url) } // Begun with the old pieces: cannot be completed.
                assertContentEquals(content, get(url).second)
            }
        }
    }

    @Test
    fun `the oldest streams leave first and a damaged one is forgotten`() = server().use { server ->
        limit = 8_000_000
        StreamProxy(cache = cache).use { proxy ->
            for ((i, key) in listOf("a", "b", "c").withIndex()) {
                get(proxy.register(server.request(), key))
                // Not walk(): the cache may be removing a folder at the same time.
                dir.listFiles().orEmpty().map { File(it, "info") }.filter { it.lastModified() > 1_000_000_000_000 }.forEach { it.setLastModified(1_000_000L * (i + 1)) }
            }
            // Room is made once the last byte is sent: the player does not wait for it.
            val deadline = System.nanoTime() + 5_000_000_000
            while (cache.usedBytes() > limit && System.nanoTime() < deadline) Thread.sleep(20)
            assertTrue(cache.usedBytes() <= limit)
            asked.clear()
            get(proxy.register(server.request(), "c"))
            assertEquals(0, asked.size)
            get(proxy.register(server.request(), "a"))
            assertEquals(1, asked.size)
            proxy.forget()
            get(proxy.register(server.request(), "a"))
            assertEquals(2, asked.size)
        }
    }

    @Test
    fun `a second reader gets the pieces as they are kept, without the server`() = server().use { server ->
        StreamProxy(cache = cache).use { proxy ->
            val url = proxy.register(server.request(), "a")
            val beside = assertNotNull(proxy.follow(url))
            val read = java.util.concurrent.CompletableFuture.supplyAsync { get(beside).second }
            Thread.sleep(300)
            assertFalse(read.isDone, "nothing is kept yet")
            get(url, "bytes=0-1500000")
            Thread.sleep(300)
            assertFalse(read.isDone, "the end is not kept yet")
            get(url)
            assertContentEquals(song, read.get(10, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(2, asked.size, "only the player asks the server: $asked")
            proxy.unfollow(beside)
            assertEquals(404, get(beside).first)
        }
    }

    @Test
    fun `a second reader is let go when nobody waits for it any more, and refused for a stream that is not kept`() = server().use { server ->
        StreamProxy(cache = cache).use { proxy ->
            assertNull(proxy.follow(proxy.register(server.request())))
            assertNull(proxy.follow("https://example.org/song"))
            val beside = assertNotNull(proxy.follow(proxy.register(server.request(), "a")))
            val read = java.util.concurrent.CompletableFuture.supplyAsync { get(beside).first }
            Thread.sleep(200)
            proxy.unfollow(beside)
            assertEquals(404, read.get(5, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(asked.isEmpty())
        }
    }
}
