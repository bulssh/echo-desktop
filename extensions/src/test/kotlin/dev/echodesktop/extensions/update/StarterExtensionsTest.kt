package dev.echodesktop.extensions.update

import dev.echodesktop.core.AppConfig
import dev.echodesktop.core.AppConfig.StarterExtension
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.extensions.FileExtensionSource
import dev.echodesktop.extensions.Fixtures
import dev.echodesktop.extensions.eapk.EapkFile
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StarterExtensionsTest {
    @TempDir
    lateinit var dir: File
    private val server = MockWebServer()
    private val files = HashMap<String, ByteArray>()
    private val requests = CopyOnWriteArrayList<String>()
    @Volatile private var online = true
    @Volatile private var limited = false
    private val paths by lazy { AppPaths(File(dir, "echo"), File(dir, "music")) }
    private val source by lazy { FileExtensionSource(paths) }

    @BeforeEach
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                requests += path
                if (!online) return MockResponse.Builder().code(503).build()
                if (limited && !path.endsWith(".eapk")) return MockResponse.Builder().code(403).build()
                val id = path.trim('/').substringBefore('/')
                val bytes = files[id] ?: return MockResponse.Builder().code(404).build()
                return if (path.endsWith(".eapk")) MockResponse.Builder().body(Buffer().write(bytes)).build()
                else MockResponse.Builder().body("""{"tag_name":"v1","assets":[{"name":"$id.eapk","browser_download_url":"${server.url("/$id/$id.eapk")}"}]}""").build()
            }
        }
        server.start()
        listOf("one", "two").forEach { files[it] = Fixtures.eapk(dir, it).readBytes() }
    }

    @AfterEach
    fun stop() = server.close()

    private fun wanted(vararg ids: String) = ids.map { StarterExtension(it, it.uppercase(), server.url("/$it/releases/latest").toString()) }

    /** A new launch: everything is read again from the disk. */
    private fun launch(list: List<StarterExtension> = wanted("one", "two")) = runBlocking {
        source.refresh()
        StarterExtensions(list, ExtensionUpdater(OkHttpClient(), allowHttp = true), source, KeyValueStore(File(paths.settings, "starter.json")), paths.cache).installMissing()
    }

    @Test
    fun `the first launch installs them, the next one asks nothing`() {
        assertEquals(StarterExtensions.Outcome(listOf("ONE", "TWO"), emptyList()), launch())
        assertEquals(setOf("one", "two"), source.extensions.value!!.map { it.getOrThrow().first.id }.toSet())
        requests.clear()
        assertEquals(StarterExtensions.Outcome(emptyList(), emptyList()), launch())
        assertEquals(emptyList(), requests.toList())
        assertEquals(emptyList(), paths.cache.listFiles().orEmpty().filter { it.name.endsWith(".eapk") })
    }

    @Test
    fun `a removed extension does not come back`() {
        launch()
        runBlocking { source.uninstall("one", deleteData = true) }
        launch()
        assertFalse(source.isInstalled("one"))
        assertTrue(source.isInstalled("two"))
    }

    @Test
    fun `an extension already there is kept as it is, even if removed later`() {
        val own = Fixtures.eapk(dir, "one", extraEntries = mapOf("mine.txt" to byteArrayOf(1)))
        runBlocking { source.install(own) }
        assertEquals(listOf("TWO"), launch().added)
        assertContentEquals(own.readBytes(), File(paths.extensions, "one.eapk").readBytes())
        runBlocking { source.uninstall("one", deleteData = true) }
        launch()
        assertFalse(source.isInstalled("one"))
    }

    @Test
    fun `without network they wait for a later try`() {
        online = false
        assertEquals(StarterExtensions.Outcome(emptyList(), listOf("ONE", "TWO")), launch())
        online = true
        assertEquals(listOf("ONE", "TWO"), launch().added)
    }

    @Test
    fun `when the releases cannot be asked, the known file is taken`() {
        limited = true
        assertEquals(listOf("ONE"), launch(wanted("one")).missing)
        assertEquals(listOf("ONE"), launch(wanted("one").map { it.copy(file = server.url("/one/one.eapk").toString()) }).added)
    }

    @Test
    fun `one that fails does not hold the others back`() {
        files.remove("one")
        assertEquals(StarterExtensions.Outcome(listOf("TWO"), listOf("ONE")), launch())
    }

    @Test
    fun `a file that is another extension is refused`() {
        files["one"] = files.getValue("two")
        assertEquals(listOf("ONE"), launch(wanted("one")).missing)
        assertFalse(source.isInstalled("one"))
        assertFalse(source.isInstalled("two"))
    }

    /** The real list, from the real releases; only where the real extensions are checked (CI). */
    @TestFactory
    fun `the bundled list can be installed`(): List<DynamicTest> {
        val list = AppConfig.load(File("../app/src/main/resources/app.json").readText(), null).starterExtensions
        assertTrue(list.isNotEmpty())
        assertTrue(list.all { ExtensionUpdater.toReleasesApi(it.url) == it.url })
        assumeTrue(System.getenv("ECHO_REAL_EXTENSIONS_DIR") != null, "only with the real extensions")
        return list.map { extension ->
            DynamicTest.dynamicTest(extension.name) {
                val updater = ExtensionUpdater(OkHttpClient())
                val remote = try {
                    runBlocking { updater.latest(extension.url) }
                } catch (e: IOException) {
                    assumeTrue("rate limiting" !in e.message.orEmpty(), "GitHub limits this machine")
                    throw e
                }
                println("${extension.name}: ${remote?.fileName} ${remote?.version}")
                runBlocking {
                    source.refresh()
                    val starters = StarterExtensions(listOf(extension), updater, source, KeyValueStore(File(paths.settings, "real.json")), paths.cache)
                    assertEquals(listOf(extension.name), starters.installMissing().added)
                }
                assertTrue(source.isInstalled(extension.id))
                val known = updater.directLink(extension.file!!)!!
                val file = runBlocking { updater.download(known, File(dir, "known.eapk")) }
                assertEquals(extension.id, EapkFile.open(file).manifest.id)
            }
        }
    }
}
