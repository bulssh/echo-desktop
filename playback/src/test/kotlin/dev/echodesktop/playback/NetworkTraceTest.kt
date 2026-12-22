package dev.echodesktop.playback

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.echodesktop.core.telemetry.PlaybackProbe
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.core.telemetry.TelemetryBackend
import dev.echodesktop.core.telemetry.TelemetryConsole
import dev.echodesktop.core.telemetry.TelemetryEvent
import dev.echodesktop.core.telemetry.TelemetrySources
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Keeps the events in memory. */
internal class MemoryBackend : TelemetryBackend {
    val events = CopyOnWriteArrayList<TelemetryEvent>()
    override val recording = true
    override val tracing = false
    override val playback = PlaybackProbe.None
    override val console: TelemetryConsole get() = error("not used")
    override fun record(event: TelemetryEvent) { events += event }
    override fun preference(kind: String, value: Boolean, extensionId: String, item: EchoMediaItem) = Unit
    val lines = CopyOnWriteArrayList<String>()
    override fun log(source: String, level: String, logger: String, message: String) { lines += "$source $level $logger $message" }
    override fun attach(sources: TelemetrySources) = Unit
    override fun sessionDetails(kind: String, values: Map<String, Any?>) = Unit
    override fun watchUi(thread: Thread, post: (Runnable) -> Unit) = Unit
    override fun close(reason: String) = Unit
}

class NetworkTraceTest {
    private val backend = MemoryBackend()

    @AfterEach fun reset() { Telemetry.backend = null }

    private fun get(server: MockWebServer, path: String, header: String? = null) {
        val client = OkHttpClient.Builder().eventListenerFactory(NetworkTrace.factory("test")).build()
        val request = Request.Builder().url(server.url(path)).apply { header?.let { header(it, "x") } }.build()
        client.newCall(request).execute().use { it.body.bytes() }
    }

    @Test
    fun `a request is timed, and a personal server is not named`() {
        Telemetry.backend = backend
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("hello").build())
            server.enqueue(MockResponse.Builder().code(404).build())
            get(server, "/a")
            get(server, "/library", header = "X-Plex-Token")
        }
        val (first, second) = backend.events
        assertEquals("network.request", first.name)
        assertEquals(200, first.props["status"])
        assertEquals(5L, first.props["received_bytes"])
        assertEquals(true, first.ok)
        assertEquals("[server]/library", second.props["url"])
        assertEquals("[server]", second.props["host"])
        assertEquals(false, second.ok)
    }

    @Test
    fun `nothing is recorded without a recorder`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse())
            get(server, "/a")
        }
        assertTrue(backend.events.isEmpty())
    }
}
