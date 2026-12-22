package dev.echodesktop.extensions

import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.eapk.InvalidExtensionException
import dev.echodesktop.extensions.loader.ExtensionFolders
import dev.echodesktop.extensions.loader.ExtensionInstantiator
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class ExtensionLoadingTest {
    @TempDir
    lateinit var dir: File

    private fun folders(name: String) = ExtensionFolders(File(dir, "$name/files"), File(dir, "$name/cache"), File(dir, "$name/ext"))

    @Test
    fun `converts dex and runs a real extension end to end`() = runTest {
        val eapk = EapkFile.open(Fixtures.eapk(dir))
        val (client, loader) = ExtensionInstantiator(File(dir, "code")).instantiate(eapk, folders("a"))
        loader.use {
            client.onInitialize()
            assertEquals("ready", File(dir, "a/files/state.txt").readText())
            val shelves = (client as HomeFeedClient).loadHomeFeed().loadAll()
            val titles = shelves.map { ((it as Shelf.Item).media as Track).title }
            assertEquals(listOf(1, 2, 3).map { "Track $it (aGVsbG8=/ready)" }, titles)
        }
    }

    @Test
    fun `each extension gets its own android shim and folders`() = runTest {
        val instantiator = ExtensionInstantiator(File(dir, "code"))
        val one = instantiator.instantiate(EapkFile.open(Fixtures.eapk(dir.resolve("x").apply { mkdirs() }, id = "one")), folders("one"))
        val two = instantiator.instantiate(EapkFile.open(Fixtures.eapk(dir.resolve("y").apply { mkdirs() }, id = "two")), folders("two"))
        one.first.onInitialize(); two.first.onInitialize()
        assertTrue(File(dir, "one/files/state.txt").isFile)
        assertTrue(File(dir, "two/files/state.txt").isFile)
        assertNotSame(one.second.loadClass("android.app.ActivityThread"), two.second.loadClass("android.app.ActivityThread"))
        one.second.close(); two.second.close()
    }

    @Test
    fun `extensions cannot see application classes`() {
        val (_, loader) = ExtensionInstantiator(File(dir, "code")).instantiate(EapkFile.open(Fixtures.eapk(dir)), folders("a"))
        loader.use {
            assertFailsWith<ClassNotFoundException> { it.loadClass("dev.echodesktop.extensions.loader.ExtensionInstantiator") }
            assertFailsWith<ClassNotFoundException> { it.loadClass("org.slf4j.LoggerFactory") }
            val error = assertFailsWith<ClassNotFoundException> { it.loadClass("android.webkit.WebView") }
            assertContains(error.message.orEmpty(), "Android API")
        }
    }

    @Test
    fun `conversion is cached by content`() {
        val instantiator = ExtensionInstantiator(File(dir, "code"))
        val eapk = EapkFile.open(Fixtures.eapk(dir))
        val first = instantiator.convertedJar(eapk)
        val stamp = first.lastModified()
        Thread.sleep(20)
        assertEquals(stamp, instantiator.convertedJar(eapk).lastModified())
    }

    @Test
    fun `rejects broken archives with clear errors`() {
        val notZip = File(dir, "bad.eapk").apply { writeText("not a zip") }
        assertFailsWith<InvalidExtensionException> { EapkFile.open(notZip) }
        assertFailsWith<InvalidExtensionException> { EapkFile.open(File(dir, "missing.eapk")) }
        assertContains(
            assertFailsWith<InvalidExtensionException> { EapkFile.open(Fixtures.eapk(dir, dexBytes = null)) }.message.orEmpty(),
            "no code",
        )
        assertFailsWith<InvalidExtensionException> {
            EapkFile.open(Fixtures.eapk(dir, manifest = "garbage".toByteArray()))
        }
    }

    @Test
    fun `corrupted dex is reported, not crashing`() {
        val eapk = EapkFile.open(Fixtures.eapk(dir, dexBytes = Fixtures.dex.copyOf(200)))
        assertFailsWith<InvalidExtensionException> {
            ExtensionInstantiator(File(dir, "code")).instantiate(eapk, folders("a"))
        }
    }

    @Test
    fun `zip bomb entries are refused`() {
        val huge = ByteArray(17 * 1024 * 1024)
        val eapk = EapkFile.open(Fixtures.eapk(dir, extraEntries = mapOf("data.bin" to huge)))
        assertFailsWith<InvalidExtensionException> { eapk.forEachResource { _, _ -> } }
    }
}
