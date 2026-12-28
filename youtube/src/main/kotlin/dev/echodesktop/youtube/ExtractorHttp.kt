package dev.echodesktop.youtube

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/** Network access of the extractor, through the HTTP client of the application. */
internal class ExtractorHttp(private val http: OkHttpClient) : Downloader() {
    override fun execute(request: Request): Response {
        val body = request.dataToSend()?.toRequestBody() ?: EMPTY.takeIf { request.httpMethod() in NEEDS_BODY }
        val call = okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), body).header("User-Agent", USER_AGENT)
        request.headers().forEach { (name, values) ->
            call.removeHeader(name)
            values.forEach { call.addHeader(name, it) }
        }
        return http.newCall(call.build()).execute().use { answer ->
            // Google's "Sorry..." page: this connection sent too many requests, the format did not change.
            val refused = answer.code == FORBIDDEN && answer.header("Content-Type").orEmpty().startsWith("text/html")
            if (answer.code == TOO_MANY_REQUESTS || refused) throw ReCaptchaException("YouTube asks for a check", request.url())
            Response(answer.code, answer.message, answer.headers.toMultimap(), answer.body.string(), answer.request.url.toString())
        }
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
        private const val FORBIDDEN = 403
        private const val TOO_MANY_REQUESTS = 429
        private val NEEDS_BODY = setOf("POST", "PUT", "PATCH")
        private val EMPTY = ByteArray(0).toRequestBody()
    }
}
