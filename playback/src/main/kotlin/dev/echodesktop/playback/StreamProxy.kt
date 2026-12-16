package dev.echodesktop.playback

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.echodesktop.core.playback.StreamRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.slf4j.LoggerFactory
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Loopback HTTP server that lets the media engine read streams it cannot open by itself:
 * raw streams produced by extensions ([Streamable.InputProvider]) and HTTP requests that
 * need custom headers, methods or bodies.
 *
 * Security: bound to 127.0.0.1 only, every stream has an unguessable 128-bit token,
 * unknown paths get 404, and only GET/HEAD are accepted from the engine.
 */
class StreamProxy(private val http: OkHttpClient = OkHttpClient()) : StreamRegistry, AutoCloseable {
    private val log = LoggerFactory.getLogger(StreamProxy::class.java)
    private val random = SecureRandom()
    private val routes = ConcurrentHashMap<String, Route>()
    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 16)
    private val executor = Executors.newCachedThreadPool { r -> Thread(r, "stream-proxy").apply { isDaemon = true } }

    private sealed interface Route
    private data class RawRoute(val provider: Streamable.InputProvider) : Route
    private data class HttpRoute(val request: NetworkRequest) : Route

    init {
        server.createContext("/") { exchange -> handle(exchange) }
        server.executor = executor
        server.start()
    }

    val port: Int get() = server.address.port

    override fun register(provider: Streamable.InputProvider): String = add(RawRoute(provider))
    override fun register(request: NetworkRequest): String = add(HttpRoute(request))
    override fun clear() = routes.clear()

    private fun add(route: Route): String {
        if (routes.size > MAX_ROUTES) routes.clear() // Bounded: old streams are never reused.
        val bytes = ByteArray(16).also(random::nextBytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        routes[token] = route
        return "http://127.0.0.1:$port/$token"
    }

    private fun handle(exchange: HttpExchange) {
        try {
            exchange.use {
                if (exchange.requestMethod !in setOf("GET", "HEAD")) return send(exchange, 405)
                val token = exchange.requestURI.path.trimStart('/')
                val route = routes[token] ?: return send(exchange, 404)
                val range = Range.parse(exchange.requestHeaders.getFirst("Range"))
                when (route) {
                    is RawRoute -> serveRaw(exchange, route.provider, range)
                    is HttpRoute -> serveHttp(exchange, route.request, exchange.requestHeaders.getFirst("Range"))
                }
            }
        } catch (e: IOException) {
            log.debug("Stream client disconnected: {}", e.message) // Normal when seeking.
        } catch (e: Exception) {
            log.warn("Stream proxy error", e)
            runCatching { send(exchange, 502) }
        }
    }

    private fun serveRaw(exchange: HttpExchange, provider: Streamable.InputProvider, range: Range?) {
        val start = range?.start ?: 0L
        val requested = range?.end?.let { it - start + 1 } ?: -1L
        val (stream, total) = runBlocking { provider.provide(start, requested) }
        stream.use { input ->
            val headers = exchange.responseHeaders
            headers["Accept-Ranges"] = "bytes"
            headers["Content-Type"] = "application/octet-stream"
            val length = when {
                requested > 0 -> requested
                total > 0 -> total - start
                else -> 0L // Unknown length: chunked.
            }
            if (range != null && total > 0) {
                headers["Content-Range"] = "bytes $start-${start + length - 1}/$total"
                exchange.sendResponseHeaders(206, if (exchange.requestMethod == "HEAD") -1 else length)
            } else {
                exchange.sendResponseHeaders(200, if (exchange.requestMethod == "HEAD") -1 else length)
            }
            if (exchange.requestMethod == "GET") copy(input, exchange)
        }
    }

    private fun serveHttp(exchange: HttpExchange, request: NetworkRequest, range: String?) {
        val headers = request.headers.toMutableMap()
        if (range != null) headers["Range"] = range
        val body = request.body?.toRequestBody()
        val upstream = Request.Builder().url(request.url).headers(headers.toHeaders())
            .method(request.method.name, if (request.method == NetworkRequest.Method.GET) null else body)
            .build()
        http.newCall(upstream).execute().use { response ->
            listOf("Content-Type", "Content-Range", "Accept-Ranges").forEach { name ->
                response.header(name)?.let { exchange.responseHeaders[name] = it }
            }
            val length = response.body.contentLength()
            exchange.sendResponseHeaders(response.code, if (exchange.requestMethod == "HEAD") -1 else length.coerceAtLeast(0))
            if (exchange.requestMethod == "GET") response.body.byteStream().use { copy(it, exchange) }
        }
    }

    private fun copy(input: InputStream, exchange: HttpExchange) {
        exchange.responseBody.use { out -> input.copyTo(out, 64 * 1024) }
    }

    private fun send(exchange: HttpExchange, code: Int) {
        exchange.sendResponseHeaders(code, -1)
        exchange.close()
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
        routes.clear()
    }

    /** A parsed single `Range: bytes=start-[end]` header. */
    data class Range(val start: Long, val end: Long?) {
        companion object {
            private val PATTERN = Regex("^bytes=(\\d{1,18})-(\\d{0,18})$")

            fun parse(header: String?): Range? {
                val match = header?.trim()?.let(PATTERN::matchEntire) ?: return null
                val start = match.groupValues[1].toLong()
                val end = match.groupValues[2].takeIf { it.isNotEmpty() }?.toLong()
                return if (end != null && end < start) null else Range(start, end)
            }
        }
    }

    private companion object {
        const val MAX_ROUTES = 256
    }
}
