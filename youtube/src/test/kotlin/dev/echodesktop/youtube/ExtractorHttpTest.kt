package dev.echodesktop.youtube

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import kotlin.test.assertEquals

class ExtractorHttpTest {
    private fun <T> answering(answer: MockResponse, block: (ExtractorHttp, String) -> T): T = MockWebServer().use { server ->
        server.start()
        server.enqueue(answer)
        block(ExtractorHttp(OkHttpClient()), server.url("/").toString())
    }

    @Test
    fun `the page of a refused connection is told apart from an unreadable answer`() {
        val sorry = MockResponse(403, headersOf("Content-Type", "text/html"), "<html>Sorry...</html>")
        assertThrows<ReCaptchaException> { answering(sorry) { http, url -> http.get(url) } }
        assertThrows<ReCaptchaException> { answering(MockResponse(429)) { http, url -> http.get(url) } }
    }

    @Test
    fun `other answers reach the extractor as they are`() {
        val refused = MockResponse(403, headersOf("Content-Type", "application/json"), "{}")
        assertEquals(403, answering(refused) { http, url -> http.get(url).responseCode() })
    }
}
