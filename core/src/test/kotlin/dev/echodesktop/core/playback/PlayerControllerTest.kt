package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.clients.TrackChapterClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toResourceUriImageHolder
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed.Companion.toFeed
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Chapter
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata
import dev.brahmkshatriya.echo.common.models.NetworkRequest
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Streamable.Media.Companion.toServerMedia
import dev.brahmkshatriya.echo.common.models.Streamable.Source.Companion.toSource
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.models.User
import dev.brahmkshatriya.echo.common.settings.Setting
import dev.brahmkshatriya.echo.common.settings.Settings
import dev.echodesktop.core.AppEvents
import dev.echodesktop.core.playback.mix.TrackMixer
import dev.echodesktop.core.extensions.ExtensionEntry
import dev.echodesktop.core.extensions.ExtensionManager
import dev.echodesktop.core.extensions.ExtensionSettingsProvider
import dev.echodesktop.core.extensions.ExtensionSource
import dev.echodesktop.core.extensions.UserStore
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerControllerTest {
    @TempDir lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterEach fun tearDown() = runBlocking { scope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin() }

    private class FakeEngine : AudioEngine {
        val loaded = CopyOnWriteArrayList<EngineSource>()
        val seeks = CopyOnWriteArrayList<Long>()
        override val state = MutableStateFlow(EngineState())
        override val events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 8)
        override val streamTitle = MutableStateFlow<StreamTitle?>(null)
        override fun load(source: EngineSource, startMs: Long, play: Boolean) {
            state.value = state.value.copy(isIdle = false, isPaused = !play, positionMs = startMs)
            loaded += source
        }
        override fun play() { state.value = state.value.copy(isPaused = false) }
        override fun pause() { state.value = state.value.copy(isPaused = true) }
        override fun stop() { state.value = EngineState() }
        override fun seekTo(positionMs: Long) { seeks += positionMs; state.value = state.value.copy(positionMs = positionMs) }
        override fun setVolume(percent: Int) {}
        override fun setEffects(effects: AudioEffects) {}
        @Volatile var heardGain = 1.0
        override fun setGain(gain: Double) { heardGain = gain }
        override fun setVideoWindow(handle: Long?) {}
        override fun close() {}
    }

    /** Same extension with a radio (only for the TrackMix tests: a radio also continues at the end of the queue). */
    private inner class FakeRadioMusic : FakeMusic(emptyList()), RadioClient {
        override suspend fun radio(item: EchoMediaItem, context: EchoMediaItem?) = if (item is Radio) error("no radio from a radio") else Radio("r-${item.id}", "Radio")
        override suspend fun loadRadio(radio: Radio) = radio
        override suspend fun loadTracks(radio: Radio): Feed<Track> =
            if (radio.id == "empty") emptyList<Track>().toFeed() else (1..30).map { Track("mix$it", "Mix $it", artists = listOf(Artist("ar${it % 6}", "Artist ${it % 6}"))) }.toFeed()
    }

    private open inner class FakeMusic(private val chapters: List<Chapter>) : ExtensionClient, TrackClient, TrackChapterClient {
        private val failed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        override suspend fun getSettingItems(): List<Setting> = emptyList()
        override fun setSettings(settings: Settings) {}
        override suspend fun loadTrack(track: Track, isDownload: Boolean) =
            if (asked.add(track.id) && (track.id == "broken" || track.id == "fails once" && failed.add(track.id))) error("server down") else track.copy(
                streamables = listOfNotNull(Streamable.server("s-${track.id}", 0), Streamable.server("other-${track.id}", 0).takeIf { track.id == "two streams" }),
                duration = track.duration.takeIf { track.id != "length only in lists" },
            )
        override suspend fun loadStreamableMedia(streamable: Streamable, isDownload: Boolean): Streamable.Media =
            if ("station" in streamable.id) Streamable.Media.Server(listOf("https://example.invalid/${streamable.id}".toSource(isLive = true)), false)
            else "https://example.invalid/${streamable.id}".toServerMedia()
        override suspend fun loadFeed(track: Track): Feed<Shelf>? = null
        override suspend fun getChapters(track: Track) = chapters
    }

    private val asked = CopyOnWriteArrayList<String>()
    private val keptKeys = CopyOnWriteArrayList<String>()

    private val registry = object : StreamRegistry {
        override val keepsStreams = true
        override fun register(provider: Streamable.InputProvider, key: String?) = "http://127.0.0.1/p"
        override fun register(request: NetworkRequest, key: String?) = request.url.also { key?.let(keptKeys::add) }
        override fun hasEnd(request: NetworkRequest) = "a video" in request.url
        override fun clear() {}
    }

    private fun controller(engine: FakeEngine, chapters: List<Chapter> = emptyList(), radio: Boolean = false, scope: CoroutineScope = this.scope, favourites: dev.echodesktop.core.library.Favourites? = null): Pair<PlayerController, AppEvents> {
        val events = AppEvents()
        val meta = Metadata("x", "", ImportType.BuiltIn, ExtensionType.MUSIC, "music", "Music", "1", "", "test")
        val source = object : ExtensionSource {
            override val extensions = flowOf(listOf(Result.success<ExtensionEntry>(meta to lazy<ExtensionClient> { if (radio) FakeRadioMusic() else FakeMusic(chapters) })))
            override suspend fun refresh() {}
        }
        val settingsProvider = object : ExtensionSettingsProvider {
            override fun settingsFor(metadata: Metadata): Settings = KeyValueStore(File(dir, "ext-${metadata.id}.json"))
            override fun globalSettings(): Settings = KeyValueStore(File(dir, "global.json"))
        }
        val users = object : UserStore {
            override val currentUsers = MutableStateFlow(emptyMap<Pair<ExtensionType, String>, String?>())
            override suspend fun users(type: ExtensionType, extensionId: String) = emptyList<User>()
            override suspend fun saveUsers(type: ExtensionType, extensionId: String, users: List<User>) {}
            override suspend fun setCurrent(type: ExtensionType, extensionId: String, userId: String?) {}
            override suspend fun remove(type: ExtensionType, extensionId: String, userId: String) {}
        }
        val settings = KeyValueStore(File(dir, "settings.json"))
        val manager = ExtensionManager(listOf(source), settings, settingsProvider, users, events, scope = scope)
        runBlocking { withTimeout(5000) { manager.music.first { it.isNotEmpty() } } }
        return PlayerController(manager, engine, registry, settings, events, File(dir, "queue.json"), scope, favourites = favourites) to events
    }

    private fun waitUntil(condition: () -> Boolean) = runBlocking {
        withTimeout(5000) { while (!condition()) kotlinx.coroutines.delay(10) }
    }

    /** Events sent before the controller listens would be lost: wait for it first. */
    private fun FakeEngine.send(event: EngineEvent) {
        waitUntil { events.subscriptionCount.value > 0 }
        events.tryEmit(event)
    }

    @Test
    fun `a stream is kept on disk as soon as a length is known`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("length only in lists", "A", duration = 60_000)))
        waitUntil { engine.loaded.size == 1 }
        assertEquals(1, keptKeys.size)
        player.play("music", listOf(Track("radio", "No length anywhere")))
        waitUntil { engine.loaded.size == 2 }
        assertEquals(1, keptKeys.size)
        // The extension gives no length, but the source does.
        player.play("music", listOf(Track("a video", "No length in the results of a search")))
        waitUntil { engine.loaded.size == 3 }
        assertEquals(2, keptKeys.size)
    }

    @Test
    fun `the next song is asked for once, while the current one plays`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.preparesNext = true
        player.play("music", listOf(Track("a", "A"), Track("b", "B"), Track("c", "C")))
        waitUntil { engine.loaded.size == 1 }
        engine.send(EngineEvent.Loaded)
        waitUntil { "b" in asked }
        assertEquals(1, engine.loaded.size)
        assertEquals(listOf("a"), player.history.items.value.map { it.item.track.id })
        player.next()
        waitUntil { engine.loaded.size == 2 }
        assertTrue(engine.loaded.last().url.endsWith("s-b"))
        assertEquals(listOf("a", "b"), asked.toList())
        // Another song than the one that was prepared.
        player.play("music", listOf(Track("d", "D")))
        waitUntil { engine.loaded.size == 3 }
        assertTrue(engine.loaded.last().url.endsWith("s-d"))
    }

    @Test
    fun `the song of the album takes the place of its video`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        val artist = listOf(Artist("x", "The Demo Band"))
        val clip = Track("clip", "Harbour (Official Video)", cover = "https://i.ytimg.com/vi/x/hq720.jpg".toImageHolder(), artists = artist, duration = 251_000)
        player.findSongs = { _, _ -> listOf(Track("song", "Harbour", artists = artist, album = Album("al", "First Album"), duration = 225_000)) }
        player.play("music", listOf(clip, Track("b", "B")))
        waitUntil { engine.loaded.size == 1 }
        assertTrue(engine.loaded.single().url.endsWith("s-song"))
        waitUntil { player.state.value.loadedTrack?.id == "song" }
        assertEquals(listOf("song", "b"), player.state.value.items.map { it.track.id })
        assertFalse(player.state.value.isVideoClip)
        // Its own length counts, not the one of the video.
        engine.state.value = engine.state.value.copy(positionMs = 224_000)
        engine.send(EngineEvent.Ended)
        waitUntil { engine.loaded.size == 2 }
        assertTrue(engine.loaded.last().url.endsWith("s-b"))
    }

    @Test
    fun `a source without likes gets the favourites of Echo`() {
        val favourites = dev.echodesktop.core.library.Favourites(File(dir, "favourites"))
        val (player, _) = controller(FakeEngine(), favourites = favourites)
        player.play("music", listOf(Track("a", "A"), Track("b", "B")))
        waitUntil { player.state.value.liked == false }
        player.toggleLike()
        waitUntil { player.state.value.liked == true }
        assertTrue(favourites.contains("music", "a"))
        // The heart of a list changes the one of the player, for the track that is playing only.
        waitUntil { runCatching { favourites.set("music", Track("a", "A"), false) }.isSuccess && player.state.value.liked == false }
        favourites.set("music", Track("b", "B"), true)
        assertEquals(false, player.state.value.liked)
        player.next()
        waitUntil { player.state.value.liked == true }
    }

    @Test
    fun `a radio station is known before its stream is loaded`() {
        val player = controller(FakeEngine()).first
        val song = Track("a", "A", artists = listOf(Artist("x", "X")))
        val seen = CopyOnWriteArrayList<Boolean>()
        val watch = scope.launch { player.state.collect { if (it.current?.track?.id == "station") seen += it.isStation } }
        player.play("music", listOf(Track("station", "Harbour FM"), song))
        waitUntil { player.state.value.isLive }
        assertTrue(player.state.value.isStation)
        waitUntil { seen.isNotEmpty() }
        assertTrue(seen.all { it }, seen.toString())
        watch.cancel()
        player.next()
        waitUntil { player.state.value.loadedTrack?.id == "a" }
        assertEquals(false, player.state.value.isStation)
        // A song without any detail is no station once its stream is known.
        player.play("music", listOf(Track("bare", "Bare")))
        waitUntil { player.state.value.current?.track?.id == "bare" && player.state.value.soundSource != null }
        assertEquals(false, player.state.value.isStation)
    }

    @Test
    fun `a video of YouTube Music is told from a song`() {
        fun state(cover: String, album: Album? = null) =
            PlayerUiState(items = listOf(QueueItem("music", Track("t", "Paper Boats", cover = cover.toImageHolder(), album = album))), index = 0, soundSource = "x")
        val still = "https://i.ytimg.com/vi/abc/hqdefault.jpg"
        assertTrue(state(still).isVideoClip)
        assertEquals(false, state(still, Album("b", "Harbour")).isVideoClip)
        assertEquals(false, state("https://yt3.googleusercontent.com/abc=w180-h180").isVideoClip)
        assertEquals(false, PlayerUiState().isVideoClip)
        assertEquals(false, state(still).noLyrics)
    }

    @Test
    fun `previous goes to the station before, however long this one has been playing`() {
        val engine = FakeEngine()
        val player = controller(engine).first
        player.play("music", listOf(Track("station 1", "Harbour FM"), Track("station 2", "Blue Tram")), 1)
        waitUntil { player.state.value.isLive && player.state.value.loadedTrack?.id == "station 2" }
        engine.state.value = engine.state.value.copy(positionMs = 60_000)
        player.previous()
        waitUntil { player.state.value.loadedTrack?.id == "station 1" }
    }

    @Test
    fun `the adverts of a station are lowered, by themselves or by hand`() {
        val engine = FakeEngine()
        val player = controller(engine).first
        fun say(text: String) { engine.streamTitle.value = StreamTitle(engine.loaded.last().url, text) }
        player.play("music", listOf(Track("station", "Harbour FM"), Track("station 2", "Bay FM")))
        waitUntil { player.state.value.isLive }
        say(AdSign.mark(AdSign(30_000), 1))
        waitUntil { engine.heardGain == AdBreaks.LOW && player.state.value.adBreak == AdBreak.Announced }
        assertEquals("Harbour FM", player.state.value.shown?.title)
        say("The Lanterns - Paper Boats")
        waitUntil { engine.heardGain == 1.0 && player.state.value.adBreak == null }
        // An advert that says its length, with nothing after it.
        say(AdSign.mark(AdSign(1_000), 2))
        waitUntil { player.state.value.adBreak != null }
        waitUntil { player.state.value.adBreak == null && engine.heardGain == 1.0 }
        // By hand: the same song goes on, the next one ends it.
        say("The Lanterns - Paper Boats")
        waitUntil { player.state.value.onAir != null }
        player.toggleAdBreak()
        waitUntil { engine.heardGain == AdBreaks.LOW }
        say("Harbour FM")
        Thread.sleep(100)
        assertEquals(AdBreak.Pointed, player.state.value.adBreak)
        say("Ada - Low Tide")
        waitUntil { engine.heardGain == 1.0 }
        // Brought back by the listener: the rest of the break is let through.
        say("AD")
        waitUntil { player.state.value.adBreak != null }
        player.toggleAdBreak()
        waitUntil { engine.heardGain == 1.0 }
        say(AdSign.mark(AdSign(30_000), 3))
        Thread.sleep(200)
        assertEquals(1.0, engine.heardGain)
        // Another station starts with all of its sound.
        say("Ada - Low Tide")
        waitUntil { player.state.value.onAir?.title == "Low Tide" }
        say("AD")
        waitUntil { engine.heardGain == AdBreaks.LOW }
        player.next()
        waitUntil { player.state.value.loadedTrack?.id == "station 2" }
        assertEquals(1.0, engine.heardGain)
        assertEquals(null, player.state.value.adBreak)
    }

    @Test
    fun `the song on air is shown, completed and kept`() {
        val engine = FakeEngine()
        val player = controller(engine).first
        val cover = "https://example.org/a.jpg".toImageHolder()
        val searched = CopyOnWriteArrayList<String>()
        player.songDetails = { searched += it.text; if (it.title == "Broken") error("no answer") else it.copy(cover = cover) }
        fun say(text: String) { engine.streamTitle.value = StreamTitle(engine.loaded.last().url, text) }
        player.play("music", listOf(Track("station", "Harbour FM"), Track("a", "A", artists = listOf(Artist("x", "X")))))
        waitUntil { player.state.value.isLive }
        say("Harbour FM")
        say("The Lanterns - Paper Boats")
        waitUntil { player.state.value.shown?.cover == cover }
        with(player.state.value) {
            assertEquals("Paper Boats", shown?.title)
            assertEquals("The Lanterns · Harbour FM", byline)
            assertEquals("Harbour FM", loadedTrack?.title) // The station stays the track: its heart, its place in the queue.
            assertTrue(isStation)
        }
        assertEquals(cover, player.heard.items.value.single().song.cover)
        say("The morning show")
        waitUntil { player.state.value.shown?.title == "The morning show" }
        assertEquals("Harbour FM", player.state.value.byline)
        say("Ada - Broken")
        waitUntil { "Ada - Broken" in searched }
        say("The Lanterns - Paper Boats") // Known: not searched again.
        waitUntil { player.state.value.onAir?.cover == cover }
        assertEquals(listOf("The Lanterns - Paper Boats", "Ada - Broken"), searched.toList())
        // Nothing more is said, then a title of the station that was left.
        engine.streamTitle.value = null
        waitUntil { player.state.value.onAir == null }
        assertEquals("Harbour FM", player.state.value.shown?.title)
        val old = engine.loaded.last().url
        player.next()
        waitUntil { player.state.value.loadedTrack?.id == "a" }
        engine.streamTitle.value = StreamTitle(old, "The Lanterns - Too Late")
        Thread.sleep(200)
        assertEquals("A", player.state.value.shown?.title)
        assertEquals("X", player.state.value.byline)
        assertEquals(listOf("Paper Boats", "Broken", "Paper Boats"), player.heard.items.value.map { it.song.title })
    }

    @Test
    fun `plays the selected track and moves through the queue`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A"), Track("b", "B")), startIndex = 0)
        waitUntil { engine.loaded.size == 1 }
        assertEquals("https://example.invalid/s-a", engine.loaded.single().url)
        player.next()
        waitUntil { engine.loaded.size == 2 }
        assertEquals(1, player.state.value.index, engine.loaded.toString() + player.state.value.items.map { it.track.id })
        assertTrue(engine.loaded.last().url.endsWith("s-b"))
    }

    @Test
    fun `covers of a restored queue are looked up again`() {
        // Saved queue: a downloaded track without cover, one with a stale local cover, one with a source cover.
        val stale = "file:///cache/covers/old.jpg".toResourceUriImageHolder()
        val online = "https://example.invalid/c.jpg".toImageHolder()
        val first = controller(FakeEngine()).first
        first.play("music", listOf(Track("dl", "Downloaded"), Track("loc", "Local", cover = stale), Track("web", "Web", cover = online)))
        waitUntil { first.state.value.loadedTrack != null }
        runBlocking { first.saveNow() }

        val fresh = "file:///cache/covers/new.jpg".toResourceUriImageHolder()
        val asked = mutableListOf<String>()
        val (player, _) = controller(FakeEngine())
        player.restoredCover = { extensionId, track ->
            asked += "$extensionId/${track.id}"
            // Same rule as the app: a source's own cover is kept, local ones are registered again.
            if (track.cover == online) null else fresh
        }
        runBlocking { player.restore() }
        val covers = player.state.value.items.associate { it.track.id to it.track.cover }
        assertEquals(listOf("music/dl", "music/loc", "music/web"), asked.distinct())
        assertEquals(fresh, covers["dl"])
        assertEquals(fresh, covers["loc"])
        assertEquals(online, covers["web"])
    }

    @Test
    fun `a restored queue is paused until the user plays it`() {
        val first = controller(FakeEngine()).first
        first.play("music", listOf(Track("a", "A")))
        waitUntil { first.state.value.loadedTrack != null }
        runBlocking { first.saveNow() }

        val engine = FakeEngine()
        val (player, _) = controller(engine)
        runBlocking { player.restore() }
        assertEquals("a", player.state.value.current?.track?.id)
        assertTrue(engine.state.value.isPaused)
        assertTrue(engine.loaded.isEmpty())
        // The "play" media key loads the track instead of only unpausing an empty engine.
        player.onRemoteCommand(RemoteCommand.Play)
        waitUntil { engine.loaded.size == 1 && !engine.state.value.isPaused }
    }

    @Test
    fun `a restored track whose first load fails still plays from the saved position`() {
        val file = File(dir, "queue.json")
        fun session(block: suspend (PlayerController, FakeEngine) -> Unit) = runBlocking {
            val job = SupervisorJob()
            val engine = FakeEngine()
            block(controller(engine, scope = CoroutineScope(job + Dispatchers.Default)).first, engine)
            job.cancelAndJoin()
        }
        session { player, engine ->
            player.play("music", listOf(Track("fails once", "A")))
            waitUntil { engine.loaded.size == 1 && player.state.value.loadedTrack != null }
            player.seekTo(61_000)
            player.saveNow()
        }
        assertTrue(file.isFile)
        session { player, engine ->
            engine.state.value = engine.state.value.copy(isIdle = true, isPaused = true)
            player.restore()
            player.togglePlay()
            waitUntil { engine.loaded.size == 1 }
            assertEquals(61_000, engine.state.value.positionMs)
            assertFalse(engine.state.value.isPaused)
        }
    }

    @Test
    fun `the position of a restored queue survives being saved again before playing`() {
        // Each run ends before the next one starts, like the application: they share the queue file.
        fun session(block: suspend (PlayerController) -> Unit) = runBlocking {
            val job = SupervisorJob()
            block(controller(FakeEngine(), scope = CoroutineScope(job + Dispatchers.Default)).first)
            job.cancelAndJoin()
        }
        session { first ->
            first.play("music", listOf(Track("a", "A"), Track("b", "B")))
            waitUntil { first.state.value.loadedTrack != null }
            first.seekTo(61_000)
            first.saveNow()
        }

        // Two restarts without playing: the engine is at 0, the saved position is not.
        repeat(2) {
            session { player ->
                player.restore()
                player.saveNow()
                assertEquals(61_000, player.state.value.resumeMs)
            }
        }
        val engine = FakeEngine()
        val player = controller(engine).first
        runBlocking { player.restore() }
        assertEquals(61_000, player.state.value.positionMs(engine.state.value))
        player.togglePlay()
        waitUntil { engine.loaded.size == 1 }
        assertEquals(61_000, engine.state.value.positionMs)
        player.next()
        waitUntil { engine.loaded.size == 2 }
        assertEquals(0, player.state.value.resumeMs)
    }

    @Test
    fun `media keys control the queue`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A"), Track("b", "B")))
        waitUntil { engine.loaded.size == 1 && !engine.state.value.isPaused }
        player.onRemoteCommand(RemoteCommand.Next)
        waitUntil { engine.loaded.size == 2 && player.state.value.index == 1 }
        player.onRemoteCommand(RemoteCommand.Previous)
        waitUntil { engine.loaded.size == 3 && player.state.value.index == 0 }
        player.onRemoteCommand(RemoteCommand.Pause)
        assertTrue(engine.state.value.isPaused)
        player.onRemoteCommand(RemoteCommand.Play)
        assertTrue(!engine.state.value.isPaused)
        player.onRemoteCommand(RemoteCommand.Play) // Already playing: must not pause.
        assertTrue(!engine.state.value.isPaused)
        player.onRemoteCommand(RemoteCommand.Stop)
        assertTrue(engine.state.value.isPaused)
        assertEquals(3, engine.loaded.size)
    }

    @Test
    fun `the system media controls follow the player`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        val seen = CopyOnWriteArrayList<SystemMediaState?>()
        scope.launch { player.systemMedia().collect { seen += it } }
        waitUntil { seen.size == 1 }
        assertEquals(null, seen.single())
        player.play("music", listOf(Track("a", "A", duration = 60_000)))
        waitUntil { seen.last()?.isPlaying == true && player.state.value.loadedTrack != null }
        assertEquals("A" to 60_000L, seen.last()?.let { it.title to it.durationMs })
        val count = seen.size
        // Small position steps are not published, a jump is.
        engine.state.value = engine.state.value.copy(positionMs = 1_000)
        engine.state.value = engine.state.value.copy(positionMs = 30_000)
        waitUntil { seen.last()?.positionMs == 30_000L }
        assertTrue(seen.drop(count).none { it?.positionMs == 1_000L })
        player.onRemoteCommand(RemoteCommand.Pause)
        waitUntil { seen.last()?.isPlaying == false }
    }

    @Test
    fun `play does nothing when the queue is empty`() {
        val engine = FakeEngine()
        controller(engine).first.togglePlay()
        assertTrue(engine.state.value.isPaused)
    }

    @Test
    fun `the end of the queue shows as paused`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A", isRadioSupported = false)))
        waitUntil { engine.loaded.size == 1 && !engine.state.value.isPaused }
        engine.state.value = engine.state.value.copy(isIdle = true)
        engine.send(EngineEvent.Ended)
        waitUntil { engine.state.value.isPaused }
    }

    @Test
    fun `a mix from the home page plays its own tracks`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine, radio = true)
        val flow = Radio("flow", "Flow")
        player.startRadio("music", flow)
        waitUntil { engine.loaded.size == 1 }
        assertEquals(30, player.state.value.items.size)
        assertEquals("mix1", player.state.value.current?.track?.id)
        // The mix stays the context, so that it goes on after its last track.
        assertEquals("flow", player.state.value.current?.context?.id)
    }

    @Test
    fun `an empty mix is said and keeps the queue`() {
        val engine = FakeEngine()
        val (player, events) = controller(engine, radio = true)
        val said = java.util.concurrent.CopyOnWriteArrayList<String>()
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { events.messages.collect { said += it.message } }
        player.play("music", listOf(Track("a", "A")))
        waitUntil { engine.loaded.size == 1 }
        player.startRadio("music", Radio("empty", "Flow"))
        waitUntil { said.isNotEmpty() }
        assertEquals("a", player.state.value.current?.track?.id)
        assertEquals(1, player.state.value.items.size)
    }

    private fun FakeEngine.played() = loaded.map { it.url.substringAfterLast("s-") }

    @Test
    fun `repeat one replays the track once and the queue goes on`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A"), Track("b", "B")))
        waitUntil { engine.loaded.size == 1 }
        player.setRepeat(RepeatMode.One)
        waitUntil { player.state.value.repeat == RepeatMode.One }
        engine.send(EngineEvent.Ended)
        waitUntil { engine.loaded.size == 2 }
        assertEquals(RepeatMode.Off, player.state.value.repeat)
        engine.send(EngineEvent.Ended)
        waitUntil { engine.loaded.size == 3 }
        assertEquals(listOf("a", "a", "b"), engine.played())
    }

    @Test
    fun `repeat all loops the queue, media keys included`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A"), Track("b", "B")), startIndex = 1)
        waitUntil { engine.loaded.size == 1 }
        player.setRepeat(RepeatMode.All)
        waitUntil { player.state.value.repeat == RepeatMode.All }
        engine.send(EngineEvent.Ended)
        waitUntil { engine.loaded.size == 2 }
        player.onRemoteCommand(RemoteCommand.Previous)
        waitUntil { engine.loaded.size == 3 }
        player.onRemoteCommand(RemoteCommand.Next)
        waitUntil { engine.loaded.size == 4 }
        assertEquals(listOf("b", "a", "b", "a"), engine.played())
        assertEquals(RepeatMode.All, player.state.value.repeat)
    }

    @Test
    fun `repeat all keeps looping a single track`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A")))
        waitUntil { engine.loaded.size == 1 }
        player.setRepeat(RepeatMode.All)
        waitUntil { player.state.value.repeat == RepeatMode.All }
        for (count in 2..4) {
            engine.send(EngineEvent.Ended)
            waitUntil { engine.loaded.size == count && !engine.state.value.isPaused }
        }
    }

    @Test
    fun `repeat all ends a running TrackMix so that the queue can loop`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine, radio = true)
        player.play("music", listOf(Track("a", "A", artists = listOf(Artist("s", "Seed")))))
        waitUntil { engine.loaded.size == 1 }
        player.toggleTrackMix()
        waitUntil { player.state.value.trackMix }
        player.setRepeat(RepeatMode.All)
        waitUntil { player.state.value.repeat == RepeatMode.All }
        assertTrue(!player.state.value.trackMix)
        val size = player.state.value.items.size
        player.jumpTo(size - 1)
        waitUntil { engine.loaded.size == 2 }
        engine.send(EngineEvent.Ended)
        waitUntil { engine.loaded.size == 3 && player.state.value.index == 0 }
        assertEquals(size, player.state.value.items.size)
    }

    @Test
    fun `a downloaded copy is played instead of streaming`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        val file = File(dir, "a.mp3").apply { writeBytes(ByteArray(16)) }
        player.downloadedFile = { ext, track -> if (ext == "music" && track.id == "a") file else null }
        player.play("music", listOf(Track("a", "A")))
        waitUntil { engine.loaded.isNotEmpty() }
        assertEquals(file.absolutePath, engine.loaded.single().url)
    }

    @Test
    fun `a missing downloaded file falls back to streaming`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.downloadedFile = { _, _ -> File(dir, "deleted.mp3") }
        player.play("music", listOf(Track("a", "A")))
        waitUntil { engine.loaded.isNotEmpty() }
        assertTrue(engine.loaded.single().url.startsWith("https://"))
    }

    @Test
    fun `a downloaded copy that does not play falls back to streaming`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        val file = File(dir, "a.mp3").apply { writeBytes(ByteArray(16)) }
        player.downloadedFile = { _, _ -> file }
        player.play("music", listOf(Track("a", "A")))
        waitUntil { engine.loaded.isNotEmpty() }
        engine.send(EngineEvent.Error("loading failed"))
        waitUntil { engine.loaded.size == 2 }
        assertTrue(engine.loaded.last().url.startsWith("https://"), engine.loaded.toString())
    }

    @Test
    fun `a stream cut short is reloaded where it stopped, still paused`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A", duration = 200_000), Track("b", "B", duration = 200_000)))
        waitUntil { engine.loaded.size == 1 && player.state.value.loadedTrack != null }
        engine.state.value = engine.state.value.copy(positionMs = 30_000, isPaused = true)
        engine.events.tryEmit(EngineEvent.Ended)
        waitUntil { engine.loaded.size == 2 }
        assertTrue(engine.loaded.last().url.endsWith("s-a"), engine.loaded.toString())
        assertEquals("a", player.state.value.current?.track?.id)
        assertTrue(engine.state.value.isPaused)
        assertEquals(30_000, engine.state.value.positionMs)
    }

    @Test
    fun `the real end of a track moves on`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A", duration = 200_000), Track("b", "B", duration = 200_000)))
        waitUntil { engine.loaded.size == 1 && player.state.value.loadedTrack != null }
        engine.state.value = engine.state.value.copy(positionMs = 199_500)
        engine.events.tryEmit(EngineEvent.Ended)
        waitUntil { engine.loaded.size == 2 }
        assertTrue(engine.loaded.last().url.endsWith("s-b"), engine.loaded.toString())
    }

    @Test
    fun `an extension error is reported and does not crash the player`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("broken", "Broken"), Track("b", "B")))
        // The failing track is skipped to the next one.
        waitUntil { engine.loaded.any { it.url.endsWith("s-b") } || player.state.value.error != null }
    }

    @Test
    fun `skip chapters are jumped over`() {
        val engine = FakeEngine()
        val chapters = listOf(Chapter("intro", 0, 10_000, Chapter.SkipType.SKIP), Chapter("song", 10_000))
        val (player, _) = controller(engine, chapters)
        player.play("music", listOf(Track("a", "A")))
        waitUntil { player.state.value.chapters.size == 2 }
        engine.state.value = engine.state.value.copy(positionMs = 500)
        waitUntil { engine.seeks.contains(10_000L) }
    }

    @Test
    fun `an engine error after a new pick retries the picked track, never the previous one`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A"), Track("b", "B")))
        waitUntil { engine.loaded.size == 1 }
        player.play("music", listOf(Track("c", "C"), Track("d", "D")))
        waitUntil { engine.loaded.size == 2 && player.state.value.loadedTrack?.id == "c" }
        // (Errors of a replaced file are dropped by the engine itself, see MpvEngineTest.)
        engine.send(EngineEvent.Error("loading failed"))
        waitUntil { engine.loaded.size == 3 }
        assertTrue(engine.loaded.last().url.endsWith("s-c"), engine.loaded.toString())
        assertEquals("c", player.state.value.current?.track?.id)
    }

    @Test
    fun `a stream in an unknown format is replaced by the other one of the track`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("two streams", "A")))
        for (stream in listOf("s-two streams", "other-two streams")) {
            waitUntil { engine.loaded.lastOrNull()?.url?.endsWith(stream) == true && !player.state.value.isLoading }
            engine.send(EngineEvent.Error("unrecognized file format", unreadable = true))
        }
        waitUntil { player.state.value.error == "unrecognized file format" }
        assertEquals(2, engine.loaded.size)
    }

    @Test
    fun `a track that keeps failing shows its error instead of loading forever`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine)
        player.play("music", listOf(Track("a", "A")))
        // An address refused at once is asked for again several times: each try gets another one.
        for (tries in 1..4) {
            waitUntil { engine.loaded.size == tries && !player.state.value.isLoading }
            assertEquals(null, player.state.value.error)
            engine.send(EngineEvent.Error("loading failed"))
        }
        waitUntil { player.state.value.error == "loading failed" }
        assertTrue(player.history.items.value.isEmpty())
        // Nothing is left of it with the queue.
        player.clear()
        waitUntil { player.state.value.current == null && player.state.value.error == null }
        assertEquals(false, player.state.value.isLoading)
        assertEquals(4, engine.loaded.size)
    }

    @Test
    fun `TrackMix fills the queue from the current track and stops on a new queue`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine, radio = true)
        player.play("music", listOf(Track("a", "A"), Track("b", "B")))
        waitUntil { engine.loaded.isNotEmpty() }
        player.toggleTrackMix()
        waitUntil { player.state.value.trackMix }
        val ids = player.state.value.items.map { it.track.id }
        assertEquals("a", ids.first())
        assertEquals(1 + TrackMixer.BATCH, ids.size, ids.toString())
        assertTrue(ids.drop(1).all { it.startsWith("mix") } && ids.toSet().size == ids.size)
        player.play("music", listOf(Track("c", "C")))
        waitUntil { !player.state.value.trackMix && player.state.value.items.size == 1 }
    }

    @Test
    fun `TrackMix toggles off and keeps the queued tracks`() {
        val engine = FakeEngine()
        val (player, _) = controller(engine, radio = true)
        player.play("music", listOf(Track("a", "A")))
        waitUntil { engine.loaded.isNotEmpty() }
        player.toggleTrackMix()
        waitUntil { player.state.value.trackMix }
        player.toggleTrackMix()
        waitUntil { !player.state.value.trackMix }
        assertEquals(1 + TrackMixer.BATCH, player.state.value.items.size)
    }
}
