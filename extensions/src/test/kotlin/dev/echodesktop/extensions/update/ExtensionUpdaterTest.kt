package dev.echodesktop.extensions.update

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ExtensionUpdaterTest {
    private val updater = ExtensionUpdater(OkHttpClient(), allowHttp = true)

    @Test
    fun `repository codes become short links like on Android`() {
        assertEquals("https://v.gd/extension", ExtensionUpdater.resolveLink(" extension "))
        assertEquals("https://example.com/list.json", ExtensionUpdater.resolveLink("https://example.com/list.json"))
        assertFailsWith<IllegalArgumentException> { ExtensionUpdater.resolveLink("../etc/passwd") }
        assertFailsWith<IllegalArgumentException> { ExtensionUpdater.resolveLink("a b") }
    }

    @Test
    fun `github urls become the releases api`() {
        assertEquals("https://api.github.com/repos/a/b/releases", ExtensionUpdater.toReleasesApi("https://github.com/a/b"))
        assertEquals("https://api.github.com/repos/a/b/releases", ExtensionUpdater.toReleasesApi("https://github.com/a/b.git"))
        assertEquals("https://api.github.com/repos/a/b/releases", ExtensionUpdater.toReleasesApi("https://github.com/a/b/releases/latest"))
        assertEquals("https://api.github.com/repos/a/b/releases", ExtensionUpdater.toReleasesApi("https://api.github.com/repos/a/b/releases"))
        assertNull(ExtensionUpdater.toReleasesApi("https://evil.example/github.com/a/b"))
        assertNull(ExtensionUpdater.toReleasesApi("http://github.com/a/b"))
    }

    @Test
    fun `the x86_64 build is chosen among ABI variants`() {
        assertEquals("echodown-x86_64-release.eapk", ExtensionUpdater.pickAsset(listOf("echodown-arm64-v8a-release.eapk", "echodown-armeabi-v7a-release.eapk", "echodown-x86_64-release.eapk")))
        assertEquals("sp.eapk", ExtensionUpdater.pickAsset(listOf("sp.eapk")))
        assertEquals("all.eapk", ExtensionUpdater.pickAsset(listOf("x-arm64.eapk", "all.eapk")))
    }

    @Test
    fun `finds an update and downloads it`(@TempDir dir: File) = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val assetUrl = server.url("/download/ext.eapk").toString()
            server.enqueue(MockResponse.Builder().body("""[{"tag_name":"v2.0","draft":false,"assets":[{"name":"ext.eapk","size":4,"browser_download_url":"$assetUrl"},{"name":"notes.txt"}]}]""").build())
            server.enqueue(MockResponse.Builder().body("""[{"tag_name":"v2.0","assets":[]}]""").build())
            server.enqueue(MockResponse.Builder().body("EAPK").build())
            val api = server.url("/repos/a/b/releases").toString()
            val update = updater.findUpdate(api, "1.0")!!
            assertEquals("v2.0", update.version)
            assertNull(updater.findUpdate(api, "2.0"))
            val file = updater.download(update, File(dir, "x.eapk"))
            assertEquals("EAPK", file.readText())
        }
    }

    @Test
    fun `the last published release counts, whatever the order of the list`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val api = server.url("/repos/a/b/releases").toString()
            fun release(tag: String, published: String, file: String = "a.eapk", trial: Boolean = false) =
                """{"tag_name":"$tag","published_at":"$published","prerelease":$trial,"assets":[{"name":"$file","browser_download_url":"${server.url("/$tag/a.eapk")}"}]}"""
            fun answer(vararg releases: String) = server.enqueue(MockResponse.Builder().body(releases.joinToString(",", "[", "]")).build())
            val old = release("old", "2026-11-06T05:29:00Z")
            val new = release("new", "2026-11-06T05:44:00Z")
            answer(old, new)
            assertNull(updater.findUpdate(api, "new"))
            answer(old, new)
            assertEquals("new", updater.findUpdate(api, "old")?.version)
            // Trial versions come after, and one without a file for Echo hides nothing.
            answer(release("nightly", "2026-12-01T00:00:00Z", file = "a.other", trial = true), release("beta", "2026-12-02T00:00:00Z", trial = true), new)
            assertEquals("new", updater.latest(api)?.version)
            answer(release("nightly", "2026-12-03T00:00:00Z", file = "a.other", trial = true), release("beta", "2026-12-02T00:00:00Z", trial = true))
            assertEquals("beta", updater.latest(api)?.version)
        }
    }

    @Test
    fun `hostile responses fail cleanly`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val api = server.url("/repos/a/b/releases").toString()
            server.enqueue(MockResponse.Builder().body("{not json").build())
            assertFailsWith<Exception> { updater.latest(api) }
            server.enqueue(MockResponse.Builder().code(403).build())
            assertFailsWith<IOException> { updater.latest(api) }
            server.enqueue(MockResponse.Builder().body("""[{"tag_name":"v1","assets":[{"name":"a.eapk","browser_download_url":"http://evil.example/a.eapk"}]}]""").build())
            assertFailsWith<IllegalArgumentException> { updater.latest(api) }
            server.enqueue(MockResponse.Builder().body("[]").build())
            assertNull(updater.latest(api))
        }
    }

    @Test
    fun `repository lists are parsed`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""[{"id":"x","name":"X","url":"https://github.com/a/b"},{"name":"no id"},3]""").build())
            val list = updater.repository(server.url("/list.json").toString().replace("http://", "http://"))
            assertEquals(listOf("x"), list.map { it.id })
        }
    }

    @Test
    fun `repository lists of unknown length are parsed`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().chunkedBody("""[{"id":"x","name":"X","updateUrl":"https://github.com/a/b"}]""", 7).build())
            assertEquals(listOf("x"), updater.repository(server.url("/list.json").toString()).map { it.id })
        }
    }

    @Test
    fun `a connection cut during a download leaves no partial file`(@TempDir dir: File) = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder()
                    .body(okio.Buffer().write(ByteArray(512 * 1024)))
                    .onResponseBody(mockwebserver3.SocketEffect.CloseSocket())
                    .build(),
            )
            val remote = RemoteExtension("1", "x.eapk", server.url("/x.eapk").toString(), 512 * 1024)
            val target = File(dir, "x.eapk")
            assertFailsWith<IOException> { updater.download(remote, target) }
            assertEquals(false, target.exists())
        }
    }

    @Test
    fun `an unreachable server fails with an error`(@TempDir dir: File) = runBlocking {
        val port = java.net.ServerSocket(0).use { it.localPort } // Nothing listens on this port any more.
        val remote = RemoteExtension("1", "x.eapk", "http://127.0.0.1:$port/x.eapk", 4)
        assertFailsWith<IOException> { updater.download(remote, File(dir, "x.eapk")) }
        Unit
    }
}
