package dev.echodesktop.playback

import dev.echodesktop.core.monitor.Traffic
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer

/**
 * Network interceptor that counts bytes sent (request headers and body) and received (response
 * headers, then every body byte as it is consumed) in [Traffic], for the resource monitor.
 */
class TrafficInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Sent: request line, headers and body (bodies of unknown length are not counted).
        Traffic.addSent(request.url.toString().length + request.headers.byteCount() + (request.body?.contentLength() ?: 0L).coerceAtLeast(0))
        val response = chain.proceed(request)
        Traffic.addReceived(response.headers.byteCount())
        val body = response.body
        return response.newBuilder().body(counting(body)).build()
    }

    private fun counting(body: ResponseBody): ResponseBody {
        val source = object : ForwardingSource(body.source()) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                val n = super.read(sink, byteCount)
                if (n > 0) Traffic.addReceived(n)
                return n
            }
        }.buffer()
        return source.asResponseBody(body.contentType(), body.contentLength())
    }
}
