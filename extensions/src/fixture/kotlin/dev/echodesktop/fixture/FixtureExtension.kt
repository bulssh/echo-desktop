package dev.echodesktop.fixture

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.HomeFeedClient
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import kotlinx.coroutines.delay
import java.io.File

/**
 * Test-only extension that mimics what real extensions do on Android:
 * reaches the Application through reflection, uses android.util APIs,
 * suspends, and returns Echo models.
 */
@Suppress("unused")
class FixtureExtension : ExtensionClient, HomeFeedClient {
    private var settings: Settings? = null

    private val filesDir: File by lazy {
        val app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null)
        app.javaClass.getMethod("getFilesDir").invoke(app) as File
    }

    override suspend fun getSettingItems(): List<Setting> = emptyList()

    override fun setSettings(settings: Settings) {
        this.settings = settings
    }

    override suspend fun onInitialize() {
        android.util.Log.i("Fixture", "initialised")
        File(filesDir, "state.txt").writeText("ready")
    }

    override suspend fun loadHomeFeed(): Feed<Shelf> {
        delay(1)
        val encoded = android.util.Base64.encodeToString("hello".toByteArray(), android.util.Base64.NO_WRAP)
        val state = File(filesDir, "state.txt").readText()
        val tracks = (1..3).map { Track("t$it", "Track $it ($encoded/$state)") }
        return tracks.map { Shelf.Item(it) }.toFeed()
    }
}
