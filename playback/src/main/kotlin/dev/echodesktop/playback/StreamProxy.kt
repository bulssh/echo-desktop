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
import java.util.concurrent.TimeUnit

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
    /** Where the streams registered with a key are kept; null keeps none. */
    private val cache: StreamCache? = null,
    /** Bytes of a station kept for the readers beside the player. */
    private val tapSize: Int = LiveTap.SIZE,
) : StreamRegistry, AutoCloseable {
    private val log = LoggerFactory.getLogger(StreamProxy::class.java)
    private val random = SecureRandom()
    private val routes = ConcurrentHashMap<String, Route>()
    private val server = ServerSocket(0, 16, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val executor = Executors.newCachedThreadPool { r -> Thread(r, "stream-proxy").apply { isDaemon = true } }
    private val clients = ConcurrentHashMap.newKeySet<Socket>()

    private sealed interface Route { val key: String? }
    private class RawRoute(val provider: Streamable.InputProvider, override val key: String?) : Route {
        /** Of the whole file, once it is known. */
        @Volatile private var size = 0L

        /**
         * The stream from [start], and the size of the whole file or a value below 1. Extensions give what is left from
         * [start], as the player of Android wants it, and others the size of the file: only at the very start is it the same.
         */
        fun read(start: Long, length: Long, known: Long?): Pair<InputStream, Long> = runBlocking {
            val (stream, given) = provider.provide(start, length)
            when {
                start == 0L && length < 0 -> size = given
                // What is kept on disk may be of another file: its size is only believed when the source agrees.
                known != null && (given == known || given == known - start) -> size = known
                size <= 0 || known != null -> size = provider.provide(0, -1).let { (whole, all) -> whole.close(); all }
            }
            stream to size
        }
    }
    private class HttpRoute(val request: NetworkRequest, override val key: String?) : Route {
        /** What the player last received, when it is a station. */
        @Volatile var tap: LiveTap? = null
    }

    /** What the player receives of a station, from the byte [from] on. */
    private class TapRoute(val tap: LiveTap, val from: Long) : Route { override val key: String? get() = null }

    /** What another route keeps on disk, piece after piece: nothing is asked to the source. */
    private data class FollowRoute(override val key: String) : Route

    /** Keys of the last streams registered: a track has two at most, picture and sound. */
    @Volatile private var lastKeys = emptyList<String>()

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

        /** The position is past the end. The length goes with it: a player that asks for the very end then knows that it has it all. */
        fun pastEnd(total: Long) {
            head(416, mapOf("Content-Range" to "bytes */$total"), 0)
            out.flush()
        }

        private fun reason(code: Int) = when (code) {
            200 -> "OK"
            206 -> "Partial Content"
            302 -> "Found"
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

    override val keepsStreams: Boolean get() = cache?.isEnabled == true
    override fun register(provider: Streamable.InputProvider, key: String?): String = add(RawRoute(provider, key))
    override fun register(request: NetworkRequest, key: String?): String = add(HttpRoute(request, key))

    /** One byte is asked for: the answer tells the length of a file. The connection then serves for the stream itself. */
    override fun hasEnd(request: NetworkRequest): Boolean = try {
        val call = http.newCall(upstreamRequest(request, request.headers + ("Range" to "bytes=0-0")))
        call.timeout().timeout(LENGTH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        call.execute().use { answer ->
            logRefusal(answer)
            val total = answer.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            (answer.code == 206 && total != null && total > 0).also { if (it) answer.body.bytes() }
        }
    } catch (e: IOException) {
        log.debug("The length of a stream is unknown: {}", e.message)
        false
    }

    /** Live streams go through here so that the adverts they announce reach the player. */
    @Volatile override var marksAdverts = false

    override fun clear() = routes.clear()

    override fun forget() {
        lastKeys.forEach { cache?.entry(it)?.delete() }
        lastKeys = emptyList()
    }

    /**
     * Address of the same sound as [url], for a reader beside the player: it gets the pieces that the player has downloaded
     * and waits for the others, so that nothing is downloaded twice. Null when this stream is not kept. To be given back to [unfollow].
     */
    fun follow(url: String): String? {
        val key = url.removePrefix("http://127.0.0.1:$port/").takeIf { it != url }?.let { routes[it] }?.key ?: return null
        return if (keepsStreams) add(FollowRoute(key)) else null
    }

    /** Whether [url] is an address of this server. */
    fun owns(url: String) = url.startsWith("http://127.0.0.1:$port/")

    /** What the player has received of the station [url]; null when it is none, or does not go through here. */
    fun tap(url: String): LiveTap? = (routes[url.substringAfterLast('/')] as? HttpRoute)?.takeIf { owns(url) }?.tap

    /** Address of the sound of [tap] from the byte [from] on, without an end. To be given back to [unfollow]. */
    fun replay(tap: LiveTap, from: Long): String = add(TapRoute(tap, from))

    fun unfollow(url: String) { routes.remove(url.substringAfterLast('/')) }

    private fun add(route: Route): String {
        if (routes.size > MAX_ROUTES) routes.clear() // Bounded: old streams are never reused.
        if (route !is FollowRoute) route.key?.let { lastKeys = (lastKeys + it).takeLast(2) }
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
        val key = route.key
        if (route is FollowRoute) return serveFollowed(request, response, token, (cache ?: return response.empty(404)).entry(route.key))
        if (cache != null && key != null && cache.isEnabled && serveKept(request, response, cache, cache.entry(key)) { start, known -> open(route, start, known) }) return
        when (route) {
            is RawRoute -> serveRaw(request, response, route)
            is HttpRoute -> serveHttp(request, response, route)
            is TapRoute -> serveTap(response, route, token)
            is FollowRoute -> Unit
        }
    }

    private fun serveFollowed(request: ClientRequest, response: Response, token: String, entry: StreamCache.Entry) {
        // Waits for what [find] looks for as long as the reader is interested; the player may be paused with a full buffer.
        fun <T> awaited(limitMs: Long, find: () -> T?): T? {
            val start = System.nanoTime()
            while (routes.containsKey(token) && !server.isClosed && System.nanoTime() - start < limitMs * 1_000_000) {
                find()?.let { return it }
                Thread.sleep(FOLLOW_CHECK_MS)
            }
            return null
        }
        val info = awaited(FOLLOW_START_MS) { entry.info() } ?: return response.empty(404)
        // Many readers look at the end of a file first (tags): they would wait for all of it. Until it is there, only from start to end.
        val whole = (0..(info.total - 1) / StreamCache.PIECE).all { entry.has(it, info) }
        val range = if (whole) Range.parse(request.header("Range")) else null
        val start = range?.start ?: 0L
        if (start >= info.total) return response.pastEnd(info.total)
        val end = minOf(range?.end ?: Long.MAX_VALUE, info.total - 1)
        val headers = linkedMapOf("Accept-Ranges" to if (whole) "bytes" else "none", "Content-Type" to (info.type ?: "application/octet-stream"))
        if (range != null) headers["Content-Range"] = "bytes $start-$end/${info.total}"
        response.head(if (range != null) 206 else 200, headers, end - start + 1)
        response.out.flush()
        if (request.method != "GET") return
        var position = start
        while (position <= end) {
            val index = position / StreamCache.PIECE
            val piece = awaited(FOLLOW_PIECE_MS) { entry.read(index, info) } ?: throw IOException("This part of the stream was not played")
            val from = (position - index * StreamCache.PIECE).toInt()
            val length = minOf(piece.size - from.toLong(), end - position + 1).toInt()
            response.out.write(piece, from, length)
            response.out.flush()
            position += length
        }
    }

    /** The source of a stream, read from a given position to its end. */
    private class Upstream(val input: InputStream, val info: StreamCache.Info, private val connection: AutoCloseable) : AutoCloseable {
        override fun close() { runCatching { connection.close() } }
    }

    /** Null when the source cannot start at any position or does not tell its length: it is then not kept. */
    private fun open(route: Route, start: Long, known: Long?): Upstream? = when (route) {
        is RawRoute -> {
            val (stream, total) = route.read(start, -1, known)
            if (total > 0) Upstream(stream, StreamCache.Info(total, null), stream) else { stream.close(); null }
        }
        is FollowRoute, is TapRoute -> null
        is HttpRoute -> {
            val answer = http.newCall(upstreamRequest(route.request, route.request.headers + ("Range" to "bytes=$start-"))).execute()
            logRefusal(answer)
            val total = when (answer.code) {
                206 -> answer.header("Content-Range")?.takeIf { it.startsWith("bytes $start-") }?.substringAfterLast('/')?.toLongOrNull()
                200 -> answer.body.contentLength().takeIf { start == 0L && answer.header("Accept-Ranges").equals("bytes", ignoreCase = true) }
                else -> null
            }
            if (total != null && total > 0) {
                Upstream(answer.body.byteStream(), StreamCache.Info(total, answer.header("Content-Type")), answer)
            } else {
                answer.close()
                null
            }
        }
    }

    /**
     * Answers with the pieces kept on disk and asks the source only for the others, which are kept in
     * turn. False when this stream cannot be kept: nothing has been sent yet.
     */
    private fun serveKept(request: ClientRequest, response: Response, cache: StreamCache, entry: StreamCache.Entry, open: (Long, Long?) -> Upstream?): Boolean {
        val range = Range.parse(request.header("Range"))
        val start = range?.start ?: 0L
        val known = entry.info()
        val first = if (known == null) open(start, null) ?: return false else null
        val info = known ?: first!!.info
        if (first != null && !cache.accepts(info.total)) {
            first.close()
            return false
        }
        if (start >= info.total) {
            first?.close()
            response.pastEnd(info.total)
            return true
        }
        val end = minOf(range?.end ?: Long.MAX_VALUE, info.total - 1)
        val headers = linkedMapOf("Accept-Ranges" to "bytes", "Content-Type" to (info.type ?: "application/octet-stream"))
        if (range != null) headers["Content-Range"] = "bytes $start-$end/${info.total}"
        response.head(if (range != null) 206 else 200, headers, end - start + 1)
        if (request.method != "GET") {
            first?.close()
            return true
        }
        try {
            KeptCopy(entry, info, open, first).use { it.copy(start, end, response.out) }
        } finally {
            cache.trim(entry)
        }
        return true
    }

    /** One answer made of kept and downloaded pieces. */
    private inner class KeptCopy(
        private val entry: StreamCache.Entry, private val info: StreamCache.Info, private val open: (Long, Long?) -> Upstream?, private var upstream: Upstream?,
    ) : AutoCloseable {
        private var attempt = 0
        private val buffer = ByteArray(64 * 1024)

        fun copy(start: Long, end: Long, out: OutputStream) {
            var position = start
            while (position <= end) {
                val index = position / StreamCache.PIECE
                val kept = if (upstream == null) entry.read(index, info) else null
                position += if (kept != null) {
                    val from = (position - index * StreamCache.PIECE).toInt()
                    val length = minOf(kept.size - from.toLong(), end - position + 1).toInt()
                    out.write(kept, from, length)
                    length.toLong()
                } else {
                    download(index, position, end, out)
                }
            }
            out.flush()
        }

        /** Sends what the source gives of piece [index] from [position], and keeps the piece when it is whole. */
        private fun download(index: Long, position: Long, end: Long, out: OutputStream): Long {
            val pieceStart = index * StreamCache.PIECE
            val size = StreamCache.sizeOf(index, info)
            val piece = if (position == pieceStart) ByteArray(size.toInt()) else null
            val wanted = minOf(pieceStart + size, end + 1) - position
            var copied = 0L
            while (copied < wanted) {
                val n = try {
                    source(position + copied).input.read(buffer, 0, minOf(buffer.size.toLong(), wanted - copied).toInt())
                } catch (e: IOException) {
                    resumeAfter(position + copied, out, e)
                    0
                }
                if (n < 0) {
                    resumeAfter(position + copied, out, IOException("The stream ended before its announced length"))
                    continue
                }
                out.write(buffer, 0, n)
                if (piece != null) buffer.copyInto(piece, copied.toInt(), 0, n)
                copied += n
            }
            if (piece != null && copied == size) entry.write(index, piece, info)
            // What follows is on disk: no need to download it again.
            if (pieceStart + size < info.total && entry.has(index + 1, info)) close()
            return copied
        }

        private fun source(position: Long): Upstream = upstream ?: run {
            val opened = open(position, info.total) ?: throw IOException("The source no longer answers")
            if (opened.info.total != info.total) {
                opened.close()
                entry.delete()
                attempt = resumeAttempts // Another file: the pieces already sent cannot be completed.
                throw IOException("The stream has changed since it was kept")
            }
            opened.also { upstream = it }
        }

        private fun resumeAfter(position: Long, out: OutputStream, cause: IOException) {
            out.flush()
            close()
            if (attempt >= resumeAttempts) throw cause
            attempt++
            log.info("Stream cut at {} bytes, resuming (attempt {})", position, attempt)
            Telemetry.event("network.stream_resumed") { this["written_bytes"] = position; this["attempt"] = attempt }
            Thread.sleep(RESUME_BACKOFF_MS shl (attempt - 1))
        }

        override fun close() {
            upstream?.close()
            upstream = null
        }
    }

    private fun serveRaw(request: ClientRequest, response: Response, route: RawRoute) {
        val range = Range.parse(request.header("Range"))
        val start = range?.start ?: 0L
        val requested = range?.end?.let { it - start + 1 } ?: -1L
        val (stream, total) = route.read(start, requested, null)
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

    private fun serveTap(response: Response, route: TapRoute, token: String) {
        response.head(200, emptyMap(), null)
        val buffer = ByteArray(16 * 1024)
        var at = route.from
        while (routes[token] === route && !server.isClosed) {
            val n = route.tap.read(at, buffer, FOLLOW_CHECK_MS)
            if (n < 0) return
            if (n == 0) continue
            response.out.write(buffer, 0, n)
            response.out.flush()
            at += n
        }
    }

    private fun serveHttp(request: ClientRequest, response: Response, route: HttpRoute) {
        val upstream = route.request
        val clientRange = request.header("Range")
        val headers = upstream.headers.toMutableMap()
        // Radio stations: the engine reads the titles sent between the pieces of sound, when it is told where they are.
        request.header(ICY_REQUEST)?.let { headers[ICY_REQUEST] = it }
        if (clientRange != null) headers["Range"] = clientRange
        http.newCall(upstreamRequest(upstream, headers)).execute().use { first ->
            logRefusal(first)
            // A list of addresses is not a sound: the engine opens it itself, since what it holds depends on where it comes from.
            if (upstream.headers.isEmpty() && first.isSuccessful && isList(first)) {
                return response.head(302, mapOf("Location" to first.request.url.toString()), 0)
            }
            val forwarded = linkedMapOf<String, String>()
            listOf("Content-Type", "Content-Range", "Accept-Ranges").forEach { name -> first.header(name)?.let { forwarded[name] = it } }
            first.headers.forEach { (name, value) -> if (name.startsWith("icy-", ignoreCase = true)) forwarded[name] = value }
            val length = first.body.contentLength()
            response.head(first.code, forwarded, length.takeIf { it >= 0 })
            if (request.method != "GET") return
            // Titles come at a fixed distance from the start of the connection: such a stream cannot go on with another one.
            val canResume = first.header("icy-metaint") == null && first.code in 200..299 && upstream.method == NetworkRequest.Method.GET &&
                (first.code == 206 || first.header("Accept-Ranges").equals("bytes", ignoreCase = true))
            val parsed = Range.parse(clientRange)
            val requestedStart = parsed?.start ?: 0L
            var written = 0L
            val textEvery = first.header("icy-metaint")?.trim()?.toIntOrNull()?.takeIf { it > 0 && marksAdverts }
            // No length, no end: a station. Its texts would spoil the sound if they stayed in.
            val tap = if (length < 0 && first.code == 200 && route.key == null && (textEvery != null || first.header("icy-metaint") == null)) LiveTap(tapSize) else null
            var input: InputStream = first.body.byteStream().let { if (textEvery != null) StationRelay(it, textEvery, tap) else tap?.on(it) ?: it }
            if (tap != null) route.tap = tap
            var attempt = 0
            try { while (true) {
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
            } } finally { tap?.close() }
        }
    }

    private fun isList(answer: okhttp3.Response): Boolean {
        val type = answer.header("Content-Type").orEmpty().lowercase()
        return LISTS.any { it in type } || answer.request.url.encodedPath.lowercase().let { path -> LIST_FILES.any(path::endsWith) }
    }

    private fun upstreamRequest(request: NetworkRequest, headers: Map<String, String>): Request {
        val body = request.body?.toRequestBody()
        return Request.Builder().url(request.url).headers(headers.toHeaders())
            .method(request.method.name, if (request.method == NetworkRequest.Method.GET) null else body)
            .build()
    }

    /** Why a stream does not play. The address itself is not written: it opens the stream to anyone, and holds the IP address. */
    private fun logRefusal(answer: okhttp3.Response) {
        if (answer.code < 400 || answer.code == 416) return
        val url = answer.request.url
        // What YouTube says of its streams: format, player it was given to, end of validity.
        val details = listOf("itag", "c", "expire").mapNotNull { name -> url.queryParameter(name)?.let { "$name=$it" } }
        log.warn("{} refuses a stream: HTTP {} {}, address {}", url.host, answer.code, details, Integer.toHexString(url.hashCode()))
        Telemetry.event("network.stream_refused") {
            this["host"] = url.host
            this["status"] = answer.code
            this["details"] = details.joinToString(" ")
        }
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
        val LISTS = listOf("mpegurl", "scpls", "xspf", "x-ms-asf", "dash+xml")
        val LIST_FILES = listOf(".m3u8", ".m3u", ".pls", ".xspf", ".asx", ".mpd")
        const val ICY_REQUEST = "Icy-MetaData"
        const val RESUME_ATTEMPTS = 3
        const val RESUME_BACKOFF_MS = 500L
        const val MAX_ROUTES = 256
        const val MAX_HEAD = 16 * 1024
        const val HEAD_TIMEOUT_MS = 10_000
        const val LENGTH_TIMEOUT_MS = 3_000L
        const val FOLLOW_CHECK_MS = 100L

        /** The first piece comes soon after the music starts, or never. */
        const val FOLLOW_START_MS = 30_000L
        const val FOLLOW_PIECE_MS = 15 * 60_000L
    }
}
