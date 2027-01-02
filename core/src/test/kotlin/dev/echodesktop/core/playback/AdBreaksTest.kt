package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdBreaksTest {
    @TempDir lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterEach fun tearDown() = scope.cancel()

    private class Engine(private val plays: (EngineSource) -> Boolean = { true }) : AudioEngine {
        val loaded = CopyOnWriteArrayList<Pair<String, Long>>()
        @Volatile var heardGain = 1.0
        @Volatile var closed = false
        override val state = MutableStateFlow(EngineState(isIdle = false, isPaused = false, positionMs = 60_000))
        override val events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 8)
        override fun load(source: EngineSource, startMs: Long, play: Boolean) {
            loaded += source.url to startMs
            state.value = EngineState(isIdle = !plays(source), isPaused = !play, positionMs = if (plays(source)) startMs + 5_000 else 0)
        }
        override fun play() { state.value = state.value.copy(isPaused = false) }
        override fun pause() { state.value = state.value.copy(isPaused = true) }
        override fun stop() {}
        override fun seekTo(positionMs: Long) {}
        override fun setVolume(percent: Int) {}
        override fun setEffects(effects: AudioEffects) {}
        override fun setGain(gain: Double) { heardGain = gain }
        override fun setVideoWindow(handle: Long?) {}
        override fun close() { closed = true }
    }

    private fun waitUntil(what: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!what()) { check(System.nanoTime() < end) { "waited too long" }; Thread.sleep(10) }
    }

    private fun filling(id: String, works: Boolean = true) =
        AdFilling(QueueItem("music", Track(id, id, artists = listOf(Artist("x", "X"))), null)) { if (works) EngineSource(id) else error("gone") }

    @Test
    fun `a song takes the place of the adverts, and goes on at the next ones`() {
        val station = Engine()
        val seconds = CopyOnWriteArrayList<Engine>()
        val settings = KeyValueStore(File(dir, "s.json")).apply { putString(AdBreaks.KEY_ANSWER, AdAnswer.Music.key) }
        val breaks = AdBreaks(station, settings, scope, { Engine().also(seconds::add) }, { listOf(filling("broken", works = false), filling("song")) }) {}
        breaks.onTitle(AdSign(60_000), null)
        waitUntil { station.heardGain == 0.0 && seconds.single().heardGain == 1.0 }
        // A pause is one for both.
        station.pause()
        waitUntil { seconds.single().state.value.isPaused }
        station.play()
        waitUntil { !seconds.single().state.value.isPaused }
        breaks.onTitle(null, OnAirSong("x", "x", "x"))
        waitUntil { station.heardGain == 1.0 && seconds.single().closed }
        breaks.onTitle(AdSign(60_000), null)
        waitUntil { seconds.size == 2 && seconds[1].loaded.isNotEmpty() }
        assertEquals(listOf("song" to 5_000L), seconds[1].loaded.toList())
        breaks.reset()
        assertEquals(1.0, station.heardGain)
        waitUntil { seconds[1].closed }
    }

    @Test
    fun `with nothing to play the station stays low, and the sound can be asked back`() {
        val station = Engine()
        val second = Engine()
        val settings = KeyValueStore(File(dir, "s.json")).apply { putString(AdBreaks.KEY_ANSWER, AdAnswer.Station.key) }
        val said = CopyOnWriteArrayList<AdBreak?>()
        val breaks = AdBreaks(station, settings, scope, { second }, { listOf(filling("broken", works = false)) }, onChange = said::add)
        breaks.toggle()
        waitUntil { second.closed && station.heardGain == AdBreaks.LOW }
        breaks.toggle()
        waitUntil { station.heardGain == 1.0 }
        assertEquals(listOf(AdBreak.Pointed, null), said.toList())
        assertTrue(second.loaded.isEmpty())
    }

    @Test
    fun `a text that comes just before the end of the advert does not cut it short`() {
        val station = Engine()
        val said = CopyOnWriteArrayList<AdBreak?>()
        val breaks = AdBreaks(station, KeyValueStore(File(dir, "s.json")), scope, null, { emptyList() }, onChange = said::add)
        val start = System.nanoTime()
        breaks.onTitle(AdSign(1_500), null)
        breaks.onTitle(null, OnAirSong("x", "x", "x"))
        breaks.onTitle(null, OnAirSong("y", "y", "y"))
        assertEquals(listOf<AdBreak?>(AdBreak.Announced), said.toList())
        waitUntil { said.size == 2 }
        assertTrue((System.nanoTime() - start) / 1_000_000 in 1_400..2_600)
        // Long before its end, the station has changed its mind; without a length, the next text is all there is.
        for (length in listOf(60_000L, null)) {
            breaks.onTitle(AdSign(length), null)
            breaks.onTitle(null, null)
            assertEquals(null, said.last())
        }
        assertEquals(6, said.size)
    }

    @Test
    fun `with music only, what is between two songs is lowered`() {
        val station = Engine()
        val settings = KeyValueStore(File(dir, "s.json")).apply { putBoolean(AdBreaks.KEY_SONGS_ONLY, true) }
        val said = CopyOnWriteArrayList<AdBreak?>()
        val breaks = AdBreaks(station, settings, scope, null, { emptyList() }, noSongMs = 400, onChange = said::add)
        fun song(text: String) = breaks.onTitle(null, OnAirSong(text, text, "Ada"))
        // A station that has named no song yet may never do it.
        breaks.onTitle(null, null)
        Thread.sleep(700)
        song("a")
        song("host")
        song("b")
        song("host")
        assertTrue(said.isEmpty())
        // A jingle is short.
        breaks.onTitle(null, null)
        song("c")
        Thread.sleep(700)
        assertTrue(said.isEmpty())
        // Said for the third time: a slogan, and not a song.
        song("host")
        waitUntil { said.toList() == listOf(AdBreak.NoSong) && station.heardGain == AdBreaks.LOW }
        song("d")
        waitUntil { said.last() == null && station.heardGain == 1.0 }
        // Asked back: until the next song.
        breaks.onTitle(null, null)
        waitUntil { said.size == 3 }
        breaks.toggle()
        breaks.onTitle(null, null)
        Thread.sleep(700)
        assertEquals(4, said.size)
        song("e")
        breaks.onTitle(null, null)
        waitUntil { said.size == 5 }
    }

    @Test
    fun `turned off, the adverts are left alone`() {
        val station = Engine()
        val settings = KeyValueStore(File(dir, "s.json")).apply { putBoolean(AdBreaks.KEY_ANNOUNCED, false) }
        val breaks = AdBreaks(station, settings, scope, null, { emptyList() }) { error("nothing may change") }
        breaks.onTitle(AdSign(60_000), null)
        Thread.sleep(150)
        assertEquals(1.0, station.heardGain)
    }

    @Test
    fun `the length of an opening advert counts from its first sound`() {
        val station = Engine()
        station.state.value = EngineState(isIdle = false, isPaused = false, isBuffering = true)
        val breaks = AdBreaks(station, KeyValueStore(File(dir, "s.json")), scope, null, { emptyList() }) {}
        breaks.onTitle(AdSign(1_000), null)
        breaks.onTitle(null, null)
        Thread.sleep(2_000)
        assertEquals(0.1, station.heardGain)
        station.state.value = station.state.value.copy(isBuffering = false)
        waitUntil { station.heardGain == 1.0 }
    }

    @Test
    fun `adverts that are only heard lower the station, until it is heard that they are over`() {
        val station = Engine()
        var changes = Channel<HeardAdverts>(Channel.UNLIMITED)
        val ear = object : AdvertEar { override fun listen(source: EngineSource) = changes.receiveAsFlow() }
        val said = CopyOnWriteArrayList<AdBreak?>()
        val breaks = AdBreaks(station, KeyValueStore(File(dir, "s.json")), scope, null, { emptyList() }, ear = ear) { said += it }
        breaks.listen(EngineSource("station"))
        // Known before it is heard.
        changes.trySend(HeardAdverts(62_000.0, true))
        Thread.sleep(300)
        assertTrue(said.isEmpty())
        station.state.value = station.state.value.copy(positionMs = 62_000)
        waitUntil { said.toList() == listOf(AdBreak.Heard) && station.heardGain == AdBreaks.LOW }
        // The title of a song comes at any moment.
        breaks.onTitle(null, OnAirSong("x", "x", "x"))
        Thread.sleep(150)
        assertEquals(1, said.size)
        // Asked back: these adverts are heard to their end, the next ones are lowered.
        breaks.toggle()
        waitUntil { station.heardGain == 1.0 }
        changes.trySend(HeardAdverts(62_000.0, false))
        changes.trySend(HeardAdverts(62_000.0, true))
        waitUntil { said.toList() == listOf(AdBreak.Heard, null, AdBreak.Heard) }
        // An advert that is announced, then others that are not.
        changes.trySend(HeardAdverts(62_000.0, false))
        waitUntil { said.last() == null }
        breaks.onTitle(AdSign(1_000), null)
        changes.trySend(HeardAdverts(62_000.0, true))
        Thread.sleep(3_200)
        assertEquals(AdBreak.Announced, said.last())
        assertEquals(AdBreaks.LOW, station.heardGain)
        // The connection ends, and the next one is listened to.
        val ended = changes
        changes = Channel(Channel.UNLIMITED)
        ended.close()
        waitUntil { said.last() == null && station.heardGain == 1.0 }
        changes.trySend(HeardAdverts(62_000.0, true))
        waitUntil { said.last() == AdBreak.Heard }
    }
}
