package dev.echodesktop.core

import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.echodesktop.core.playback.QualityPreference
import dev.echodesktop.core.playback.SourceResolver
import dev.echodesktop.core.playback.StreamRegistry
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SourceResolverTest {
    private val registry = object : StreamRegistry {
        val registered = mutableListOf<Any>()
        override fun register(provider: Streamable.InputProvider, key: String?) = "http://proxy/raw".also { registered += provider }
        override fun register(request: NetworkRequest, key: String?) = "http://proxy/http".also { registered += request }
        override fun clear() = registered.clear()
    }

    private fun http(url: String, q: Int, headers: Map<String, String> = emptyMap(), type: Streamable.SourceType = Streamable.SourceType.Progressive) =
        Streamable.Source.Http(NetworkRequest(url, headers), type, quality = q)

    @Test
    fun `picks quality according to preference`() {
        val server = Streamable.Media.Server(listOf(http("https://a/1", 1), http("https://a/3", 3), http("https://a/2", 2)), false)
        assertEquals("https://a/3", SourceResolver.resolve(server, QualityPreference.Highest, registry).url)
        assertEquals("https://a/2", SourceResolver.resolve(server, QualityPreference.Medium, registry).url)
        assertEquals("https://a/1", SourceResolver.resolve(server, QualityPreference.Lowest, registry).url)
    }

    @Test
    fun `progressive with headers goes through the proxy, hls keeps headers`() {
        val proxied = SourceResolver.resolve(Streamable.Media.Server(listOf(http("https://a", 1, mapOf("A" to "b"))), false), QualityPreference.Medium, registry)
        assertEquals("http://proxy/http", proxied.url)
        val hls = SourceResolver.resolve(
            Streamable.Media.Server(listOf(http("https://a.m3u8", 1, mapOf("A" to "b"), Streamable.SourceType.HLS)), false),
            QualityPreference.Medium, registry,
        )
        assertEquals(mapOf("A" to "b"), hls.headers)
    }

    @Test
    fun `drm only and dangerous urls are refused`() {
        val drm = Streamable.Source.Http(
            NetworkRequest("https://a"), decryption = Streamable.Decryption.Widevine(NetworkRequest("https://lic"), false),
        )
        val e = assertFailsWith<SourceResolver.UnsupportedStreamException> {
            SourceResolver.resolve(Streamable.Media.Server(listOf(drm), false), QualityPreference.Medium, registry)
        }
        assertTrue(e.message!!.contains("DRM"))
        listOf("javascript:alert(1)", "ftp://x", "https://a\r\nHost: evil", "C:\\\\x").forEach { url ->
            assertFailsWith<SourceResolver.UnsupportedStreamException> {
                SourceResolver.resolve(Streamable.Media.Server(listOf(http(url, 1)), false), QualityPreference.Medium, registry)
            }
        }
        assertFailsWith<SourceResolver.UnsupportedStreamException> {
            SourceResolver.resolve(Streamable.Media.Server(emptyList(), false), QualityPreference.Medium, registry)
        }
    }

    @Test
    fun `merged audio and video sources`() {
        val video = Streamable.Source.Http(NetworkRequest("https://v"), quality = 2, isVideo = true)
        val audio = http("https://a", 1)
        val source = SourceResolver.resolve(Streamable.Media.Server(listOf(video, audio), true), QualityPreference.Medium, registry)
        assertEquals("https://v", source.url)
        assertEquals(listOf("https://a"), source.externalAudio)
        assertTrue(source.isVideo)
    }

    @Test
    fun `quality badge uses the named format, else the bitrate`() {
        val flac = Streamable.Source.Http(NetworkRequest("https://a"), quality = 0, title = "FLAC 16-bit")
        assertEquals("FLAC", SourceResolver.qualityLabel(flac))
        assertEquals("320 kbps", SourceResolver.qualityLabel(http("https://b", 320)))
        assertEquals("FLAC", SourceResolver.qualityLabel(http("https://c", 1411)))
        assertEquals("MP3 128", SourceResolver.qualityLabel(Streamable.Source.Http(NetworkRequest("https://d"), quality = 128, title = "mp3")))
        assertEquals(null, SourceResolver.qualityLabel(http("https://e", 0)))
    }

    @Test
    fun `decoded format gives a technical badge`() {
        val f = dev.echodesktop.core.playback.AudioFormat::class
        assertEquals("FLAC", dev.echodesktop.core.playback.AudioFormat("flac", 900_000, 44_100).label())
        assertEquals("FLAC · 96 kHz", dev.echodesktop.core.playback.AudioFormat("flac", null, 96_000).label())
        assertEquals("MP3 320 kbps", dev.echodesktop.core.playback.AudioFormat("mp3", 319_500, 44_100).label())
        assertEquals("AAC 256 kbps", dev.echodesktop.core.playback.AudioFormat("aac", 262_000, 44_100).label())
        assertEquals("OPUS 141 kbps", dev.echodesktop.core.playback.AudioFormat("opus", 141_000, 48_000).label())
        assertEquals("MP3", dev.echodesktop.core.playback.AudioFormat("mp3", null, null).label())
        assertEquals(null, dev.echodesktop.core.playback.AudioFormat(null, null, null).label())
        check(f.simpleName == "AudioFormat")
    }
}
