package dev.echodesktop.playback

import dev.echodesktop.core.telemetry.Telemetry
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * Times every request of a client for the debug telemetry. The recorder masks the secrets of the
 * address; headers and bodies are never read. [purpose] tells what the client is used for.
 */
class NetworkTrace private constructor(private val purpose: String) : EventListener() {
    private val start = System.nanoTime()
    private var dnsAt = 0L
    private var connectAt = 0L
    private var tlsAt = 0L
    private var dnsMs: Long? = null
    private var connectMs: Long? = null
    private var tlsMs: Long? = null
    private var ttfbMs: Long? = null
    private var connected = false
    private var protocol: String? = null
    private var status: Int? = null
    private var received = 0L
    private var sent = 0L

    private fun since(from: Long) = (System.nanoTime() - from) / 1_000_000

    override fun dnsStart(call: Call, domainName: String) { dnsAt = System.nanoTime() }
    override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) { dnsMs = since(dnsAt) }
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) { connectAt = System.nanoTime() }
    override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) { connectMs = since(connectAt); connected = true }
    override fun secureConnectStart(call: Call) { tlsAt = System.nanoTime() }
    override fun secureConnectEnd(call: Call, handshake: Handshake?) { tlsMs = since(tlsAt) }
    override fun connectionAcquired(call: Call, connection: Connection) { protocol = connection.protocol().toString() }
    override fun requestBodyEnd(call: Call, byteCount: Long) { sent += byteCount }
    override fun responseHeadersEnd(call: Call, response: Response) {
        ttfbMs = since(start)
        status = response.code
    }
    override fun responseBodyEnd(call: Call, byteCount: Long) { received += byteCount }

    override fun callEnd(call: Call) = record(call, null)
    override fun callFailed(call: Call, ioe: IOException) = record(call, ioe)

    private fun record(call: Call, failure: IOException?) = Telemetry.event("network.request") {
        val url = call.request().url
        // A Plex server is the user's own machine: its address is not recorded, whatever its name.
        val personal = url.port == PLEX_PORT || url.queryParameterNames.any { it.startsWith("X-Plex", ignoreCase = true) } ||
            call.request().headers.names().any { it.startsWith("X-Plex", ignoreCase = true) }
        this["method"] = call.request().method
        this["host"] = if (personal) "[server]" else url.host
        this["url"] = if (personal) "[server]" + url.encodedPath else url.toString()
        this["status"] = status
        this["protocol"] = protocol
        this["dns_ms"] = dnsMs
        this["connect_ms"] = connectMs
        this["tls_ms"] = tlsMs
        this["ttfb_ms"] = ttfbMs
        this["received_bytes"] = received
        this["sent_bytes"] = sent
        this["purpose"] = purpose
        this["reused_connection"] = !connected && failure == null
        this["error"] = failure?.let { it.javaClass.simpleName }
        durationMs = since(start)
        // Stopping a stream (next track, seek) cancels its request: that is not a failure.
        ok = if (call.isCanceled()) null else failure == null && (status ?: 0) < HTTP_ERROR
        message = failure?.message
    }

    companion object {
        private const val PLEX_PORT = 32400
        private const val HTTP_ERROR = 400

        /** Without a recorder (release builds) requests get OkHttp's empty listener. */
        fun factory(purpose: String) = EventListener.Factory { if (Telemetry.backend?.recording == true) NetworkTrace(purpose) else EventListener.NONE }
    }
}
