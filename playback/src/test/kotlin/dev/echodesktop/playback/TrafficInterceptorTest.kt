package dev.echodesktop.playback

import dev.echodesktop.core.monitor.Traffic
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrafficInterceptorTest {
    @Test
    fun `counts the bytes of response bodies`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("x".repeat(5000)).build())
            val client = OkHttpClient.Builder().addNetworkInterceptor(TrafficInterceptor()).build()
            val before = Traffic.receivedBytes
            val sentBefore = Traffic.sentBytes
            val body = client.newCall(Request.Builder().url(server.url("/")).build()).execute().use { it.body.string() }
            assertEquals(5000, body.length)
            assertTrue(Traffic.receivedBytes - before in 5001..6000, "body plus headers")
            assertTrue(Traffic.sentBytes > sentBefore)
        }
    }
}
