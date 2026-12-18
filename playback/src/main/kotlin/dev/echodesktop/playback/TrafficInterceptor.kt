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
 * Network interceptor that adds every byte read from a response body to [Traffic], for the
 * resource monitor. Counting happens as the body is consumed: one addition per read call.
 */
class TrafficInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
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
