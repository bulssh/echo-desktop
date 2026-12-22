package dev.echodesktop.plex

import dev.brahmkshatriya.echo.common.clients.LoginClient
import dev.brahmkshatriya.echo.common.clients.SearchFeedClient
import dev.brahmkshatriya.echo.common.models.Feed.Companion.loadAll
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.echodesktop.extensions.eapk.EapkFile
import dev.echodesktop.extensions.loader.ExtensionFolders
import dev.echodesktop.extensions.loader.ExtensionInstantiator
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Loads the built plex.eapk exactly like the application does (dex -> JVM conversion). */
class PlexEapkLoadingTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `the packaged extension loads and works in the application loader`() = runBlocking {
        val eapk = EapkFile.open(File(System.getProperty("plex.eapk")))
        assertEquals("plex", eapk.manifest.id)
        assertEquals(ExtensionType.MUSIC, eapk.manifest.type)
        assertEquals("dev.echodesktop.plex.PlexExtension", eapk.manifest.className)

        val folders = ExtensionFolders(File(dir, "files"), File(dir, "cache"), File(dir, "music"))
        val (client, loader) = ExtensionInstantiator(File(dir, "code")).instantiate(eapk, folders)
        loader.use {
            // The extension runs from its own class loader, not from the test classpath.
            assertNotEquals<Any>(PlexExtension::class.java, client.javaClass)
            FakePlex().use { fake ->
                client.setSettings(MapSettings())
                val login = client as LoginClient.CustomInput
                assertEquals(listOf(PlexExtension.FORM_ACCOUNT, PlexExtension.FORM_SERVER), login.forms.map { it.key })
                val user = login.onLogin(PlexExtension.FORM_SERVER, mapOf("address" to fake.url, "token" to FakePlex.TOKEN)).single()
                login.setLoginUser(user)
                val shelves = (client as SearchFeedClient).loadSearchFeed("titre").loadAll()
                assertEquals(listOf("Titre 100 ✓"), shelves.filterIsInstance<Shelf.Lists.Tracks>().single().list.map { it.title })
            }
        }
    }
}
