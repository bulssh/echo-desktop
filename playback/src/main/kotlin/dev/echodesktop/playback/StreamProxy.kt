package dev.echodesktop.playback

import dev.echodesktop.core.telemetry.Telemetry
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.echodesktop.core.playback.StreamRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.slf4j.LoggerFactory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Loopback HTTP server that lets the media engine read streams it cannot open by itself:
 * raw streams produced by extensions ([Streamable.InputProvider]) and HTTP requests that
 * need custom headers, methods or bodies.
 *
 * Security: bound to 127.0.0.1 only, every stream has an unguessable 128-bit token,
 * unknown paths get 404, only GET/HEAD are accepted, request heads are size-limited.
 *
 * Robustness: one request per connection, so a broken stream is reported to the engine by
 * closing the socket (no stalled connection); an upstream cut is resumed with a range request.
 */
class StreamProxy(
    private val http: OkHttpClient = OkHttpClient(),
    /** How many times a cut upstream stream is resumed (configuration `playback.resumeAttempts`). */
    private val resumeAttempts: Int = RESUME_ATTEMPTS,
) : StreamRegistry, AutoCloseable {
    private val log = LoggerFactory.getLogger(StreamProxy::class.java)
    private val random = SecureRandom()
    private val routes = ConcurrentHashMap<String, Route>()
    private val server = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
    private val executor = Executors.newCachedThreadPool { r -> Thread(r, "stream-proxy").apply { isDaemon = true } }
    private val clients = ConcurrentHashMap.newKeySet<Socket>()

    private sealed interface Route
    private data class RawRoute(val provider: Streamable.InputProvider) : Route
    private data class HttpRoute(val request: NetworkRequest) : Route

    /** What the engine asked for. */
    private data class ClientRequest(val method: String, val path: String, val headers: Map<String, String>) {
        fun header(name: String) = headers[name.lowercase()]
    }

    private class Response(val out: OutputStream) {
        var headersSent = false
            private set

        fun head(code: Int, headers: Map<String, String>, length: Long?) {
            val sb = StringBuilder("HTTP/1.1 $code ${reason(code)}\r\n")
            headers.forEach { (k, v) -> if (k.none { it == '\r' || it == '\n' } && v.none { it == '\r' || it == '\n' }) sb.append("$k: $v\r\n") }
            if (length != null && length >= 0) sb.append("Content-Length: $length\r\n")
            sb.append("Connection: close\r\n\r\n")
            out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
            headersSent = true
        }

        fun empty(code: Int) {
            head(code, emptyMap(), 0)
            out.flush()
        }

        private fun reason(code: Int) = when (code) {
            200 -> "OK"
            206 -> "Partial Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            416 -> "Range Not Satisfiable"
            502 -> "Bad Gateway"
            else -> "Status"
        }
    }

    init {
        executor.execute(::acceptLoop)
    }

    val port: Int get() = server.localPort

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

    private fun acceptLoop() {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (e: IOException) {
                if (!server.isClosed) log.warn("Stream proxy accept failed", e)
                continue
            }
            clients += socket
            runCatching { executor.execute { serve(socket) } }.onFailure { socket.close(); clients -= socket }
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.use {
                socket.soTimeout = HEAD_TIMEOUT_MS
                val input = BufferedInputStream(socket.getInputStream())
                val out = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)
                val response = Response(out)
                val request = readHead(input)
                socket.soTimeout = 0
                try {
                    handle(request, response)
                    out.flush()
                } catch (e: IOException) {
                    log.debug("Stream ended early: {}", e.message) // Seeking, stopping or a broken upstream.
                } catch (e: Exception) {
                    log.warn("Stream proxy error", e)
                    if (!response.headersSent) runCatching { response.empty(502) }
                }
            }
        } catch (e: BadRequest) {
            log.debug("Bad request to the stream proxy: {}", e.message)
        } catch (e: IOException) {
            log.debug("Stream client disconnected: {}", e.message)
        } finally {
            clients -= socket
        }
    }

    private class BadRequest(message: String) : IOException(message)

    /** Reads the request line and headers (ASCII, at most [MAX_HEAD] bytes). */
    private fun readHead(input: InputStream): ClientRequest {
        val lines = mutableListOf<String>()
        val line = StringBuilder()
        var total = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw BadRequest("connection closed")
            if (++total > MAX_HEAD) throw BadRequest("request head too large")
            if (b == '\n'.code) {
                val text = line.toString().trimEnd('\r')
                line.setLength(0)
                if (text.isEmpty()) break
                lines += text
            } else {
                line.append(b.toChar())
            }
        }
        val parts = lines.firstOrNull()?.split(' ') ?: throw BadRequest("empty request")
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw BadRequest("malformed request line")
        val headers = lines.drop(1).mapNotNull { h ->
            val i = h.indexOf(':')
            if (i <= 0) null else h.substring(0, i).trim().lowercase() to h.substring(i + 1).trim()
        }.toMap()
        return ClientRequest(parts[0], parts[1], headers)
    }

    private fun handle(request: ClientRequest, response: Response) {
        if (request.method !in setOf("GET", "HEAD")) return response.empty(405)
        val token = request.path.substringBefore('?').trimStart('/')
        val route = routes[token] ?: return response.empty(404)
        when (route) {
            is RawRoute -> serveRaw(request, response, route.provider)
            is HttpRoute -> serveHttp(request, response, route.request)
        }
    }

    private fun serveRaw(request: ClientRequest, response: Response, provider: Streamable.InputProvider) {
        val range = Range.parse(request.header("Range"))
        val start = range?.start ?: 0L
        val requested = range?.end?.let { it - start + 1 } ?: -1L
        val (stream, total) = runBlocking { provider.provide(start, requested) }
        stream.use { input ->
            val headers = linkedMapOf("Accept-Ranges" to "bytes", "Content-Type" to "application/octet-stream")
            val length = when {
                requested > 0 -> requested
                total > 0 -> total - start
                else -> null // Unknown length: the end of the stream is the closed connection.
            }
            val code = if (range != null && total > 0) {
                headers["Content-Range"] = "bytes $start-${start + (length ?: 0) - 1}/$total"
                206
            } else {
                200
            }
            response.head(code, headers, length)
            if (request.method == "GET") pump(input, response.out)
        }
    }

    private fun serveHttp(request: ClientRequest, response: Response, upstream: NetworkRequest) {
        val clientRange = request.header("Range")
        val headers = upstream.headers.toMutableMap()
        if (clientRange != null) headers["Range"] = clientRange
        http.newCall(upstreamRequest(upstream, headers)).execute().use { first ->
            val forwarded = linkedMapOf<String, String>()
            listOf("Content-Type", "Content-Range", "Accept-Ranges").forEach { name -> first.header(name)?.let { forwarded[name] = it } }
            val length = first.body.contentLength()
            response.head(first.code, forwarded, length.takeIf { it >= 0 })
            if (request.method != "GET") return
            val canResume = first.code in 200..299 && upstream.method == NetworkRequest.Method.GET &&
                (first.code == 206 || first.header("Accept-Ranges").equals("bytes", ignoreCase = true))
            val parsed = Range.parse(clientRange)
            val requestedStart = parsed?.start ?: 0L
            var written = 0L
            var input: InputStream = first.body.byteStream()
            var attempt = 0
            while (true) {
                try {
                    written += pump(input, response.out)
                    return
                } catch (e: UpstreamException) {
                    written += e.copied
                    runCatching { input.close() }
                    if (!canResume || attempt >= resumeAttempts || (length >= 0 && written >= length)) throw e
                    attempt++
                    log.info("Upstream stream cut after {} bytes, resuming (attempt {})", written, attempt)
                    Telemetry.event("network.stream_resumed") { this["written_bytes"] = written; this["attempt"] = attempt }
                    Thread.sleep(RESUME_BACKOFF_MS shl (attempt - 1))
                    val resume = upstream.headers.toMutableMap()
                    resume["Range"] = "bytes=${requestedStart + written}-${parsed?.end ?: ""}"
                    val retry = http.newCall(upstreamRequest(upstream, resume)).execute()
                    if (retry.code != 206) {
                        retry.close()
                        throw IOException("Upstream cannot resume (HTTP ${retry.code})")
                    }
                    input = retry.body.byteStream()
                }
            }
        }
    }

    private fun upstreamRequest(request: NetworkRequest, headers: Map<String, String>): Request {
        val body = request.body?.toRequestBody()
        return Request.Builder().url(request.url).headers(headers.toHeaders())
            .method(request.method.name, if (request.method == NetworkRequest.Method.GET) null else body)
            .build()
    }

    /** Read failure on the source side, with the number of bytes already sent to the engine. */
    private class UpstreamException(cause: IOException, val copied: Long) : IOException(cause.message, cause)

    /** Copies [input] to [out]; read failures become [UpstreamException], write failures mean the engine went away. */
    private fun pump(input: InputStream, out: OutputStream): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = try {
                input.read(buffer)
            } catch (e: IOException) {
                out.flush()
                throw UpstreamException(e, total)
            }
            if (n < 0) {
                out.flush()
                return total
            }
            out.write(buffer, 0, n)
            total += n
        }
    }

    override fun close() {
        runCatching { server.close() }
        clients.forEach { runCatching { it.close() } }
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
        const val RESUME_ATTEMPTS = 3
        const val RESUME_BACKOFF_MS = 500L
        const val MAX_ROUTES = 256
        const val MAX_HEAD = 16 * 1024
        const val HEAD_TIMEOUT_MS = 10_000
    }
}
