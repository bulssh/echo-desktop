package dev.echodesktop.core.downloads

import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.MiscExtension
import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.DownloadClient
import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.helpers.Injectable
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.DownloadContext
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.Progress
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Media.Companion.toServerMedia
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.AppEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DownloadManagerTest {
    @TempDir lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterEach fun tearDown() = runBlocking { scope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin() }

    private fun meta(type: ExtensionType, id: String) =
        Metadata("x", "", ImportType.BuiltIn, type, id, id, "1", "", "test")

    private class FakeMusic : ExtensionClient, TrackClient {
        override suspend fun getSettingItems(): List<Setting> = emptyList()
        override fun setSettings(settings: Settings) {}
        override suspend fun loadTrack(track: Track, isDownload: Boolean) =
            track.copy(streamables = listOf(Streamable.server("s", 0)))
        override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media =
            "https://example.invalid/${streamable.id}".toServerMedia()
        override suspend fun loadFeed(track: Track): Feed<Shelf>? = null
    }

    private inner class FakeDownloader(val failTitle: String? = null) : ExtensionClient, DownloadClient {
        var merged = 0
        override suspend fun getSettingItems(): List<Setting> = emptyList()
        override fun setSettings(settings: Settings) {}
        override suspend fun getDownloadTracks(extensionId: String, item: EchoMediaItem, context: EchoMediaItem?) =
            listOf("a: b/c?", "CON", "ok").mapIndexed { i, t -> DownloadContext(extensionId, Track("t$i", t), i, item) }
        override val concurrentDownloads = 2
        override suspend fun selectServer(context: DownloadContext) = context.track.streamables.first()
        override suspend fun selectSources(context: DownloadContext, server: Streamable.Media.Server) = server.sources
        override suspend fun download(progressFlow: MutableStateFlow<Progress>, context: DownloadContext, source: Streamable.Source): File {
            if (context.track.title == failTitle) error("network down")
            progressFlow.value = Progress(10, 10)
            return File.createTempFile("dl-tmp", ".mp3", dir).apply { writeText(context.track.title) }
        }
        override suspend fun merge(progressFlow: MutableStateFlow<Progress>, context: DownloadContext, files: List<File>): File { merged++; return files.first() }
        override suspend fun tag(progressFlow: MutableStateFlow<Progress>, context: DownloadContext, file: File) = file
    }

    private fun manager(downloader: ExtensionClient?, stateFile: File = File(dir, "downloads.json"), free: Long? = null): DownloadManager {
        val music = MusicExtension(meta(ExtensionType.MUSIC, "music"), Injectable({ FakeMusic() }, emptyList()))
        val misc = downloader?.let { d -> MiscExtension(meta(ExtensionType.MISC, "dl"), Injectable({ d }, emptyList())) }
        val env = object : DownloadEnvironment {
            override suspend fun downloaders(): List<Extension<*>> = listOfNotNull(misc)
            override suspend fun musicExtension(id: String): Extension<*>? = music.takeIf { it.id == id }
        }
        return DownloadManager(env, AppEvents(), stateFile, File(dir, "Music"), scope, freeSpace = { free })
    }

    private fun DownloadManager.awaitAll(n: Int) = runBlocking {
        withTimeout(10_000) {
            tasks.first { list -> list.size == n && list.all { it.status == DownloadTask.Status.Completed || it.status == DownloadTask.Status.Failed } }
        }
    }

    @Test
    fun `downloads every track into a safe file name`() {
        val m = manager(FakeDownloader())
        m.enqueue("music", Album("al", "My: Album?"))
        val tasks = m.awaitAll(3)
        assertTrue(tasks.all { it.status == DownloadTask.Status.Completed }, tasks.toString())
        val names = tasks.map { File(it.file!!).name }.sorted()
        assertEquals(listOf("01 - a_ b_c_.mp3", "02 - CON.mp3", "03 - ok.mp3"), names)
        tasks.forEach { assertEquals("My_ Album_", File(it.file!!).parentFile.name) }
        // The same item is not queued twice.
        m.enqueue("music", Album("al", "My: Album?"))
        runBlocking { delay(300) }
        assertEquals(3, m.tasks.value.size)
    }

    @Test
    fun `an unwritable downloads folder fails the tasks cleanly`() {
        File(dir, "Music").writeText("a file where the folder should be") // Like a full or read-only disk.
        val m = manager(FakeDownloader())
        m.enqueue("music", Album("al", "A"))
        val tasks = m.awaitAll(3)
        assertTrue(tasks.all { it.status == DownloadTask.Status.Failed && it.error != null }, tasks.toString())
        // Temporary files of the downloader are not left behind in the work folder.
        assertTrue(dir.listFiles()!!.none { it.name.startsWith("dl-tmp") }, dir.list()!!.toList().toString())
    }

    @Test
    fun `an almost full disk stops a download before anything is written`() {
        val m = manager(FakeDownloader(), free = 1024)
        m.enqueue("music", Album("al", "A"))
        val tasks = m.awaitAll(3)
        assertTrue(tasks.all { it.status == DownloadTask.Status.Failed && it.error!!.contains("free space") }, tasks.toString())
        assertTrue(!File(dir, "Music").exists())
    }

    @Test
    fun `a failing track is reported and can be retried`() {
        val d = FakeDownloader(failTitle = "ok")
        val m = manager(d)
        m.enqueue("music", Album("al", "A"))
        val tasks = m.awaitAll(3)
        val failed = tasks.single { it.status == DownloadTask.Status.Failed }
        assertTrue(failed.error!!.contains("network down"))
        m.retry(failed.id)
        runBlocking { withTimeout(10_000) { m.tasks.first { l -> l.single { it.id == failed.id }.status == DownloadTask.Status.Failed } } }
    }

    @Test
    fun `state survives a restart and corrupt state is set aside`() {
        val state = File(dir, "downloads.json")
        val m = manager(FakeDownloader(), state)
        m.enqueue("music", Album("al", "A"))
        m.awaitAll(3)
        runBlocking { delay(200) }
        assertEquals(3, manager(FakeDownloader(), state).tasks.value.size)

        state.writeText("{not json")
        assertEquals(0, manager(FakeDownloader(), state).tasks.value.size)
        assertTrue(File(dir, "downloads.json.corrupt").isFile)
    }

    @Test
    fun `no downloader gives a clear error`() = runBlocking {
        val events = AppEvents()
        val env = object : DownloadEnvironment {
            override suspend fun downloaders(): List<Extension<*>> = emptyList()
            override suspend fun musicExtension(id: String): Extension<*>? = null
        }
        val m = DownloadManager(env, events, File(dir, "s.json"), dir, scope)
        val error = scope.async { withTimeout(5_000) { events.errors.first() } }
        delay(50)
        m.enqueue("music", Album("a", "b"))
        assertTrue(error.await() is NoDownloaderException)
    }

    @Test
    fun `file names are safe on Windows`() {
        assertEquals("_CON", FileNames.safe("CON"))
        assertEquals("_com1.txt", FileNames.safe("com1.txt"))
        assertEquals("a_b", FileNames.safe("a/b"))
        assertEquals("_", FileNames.safe("..."))
        assertEquals("x", FileNames.safe("x. . "))
        val emoji = "😀".repeat(50)
        val s = FileNames.safe(emoji, 81)
        assertTrue(s.length <= 81 && !Character.isHighSurrogate(s.last()))
    }
}
