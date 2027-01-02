package dev.echodesktop.core.playback

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.LikeClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.clients.TrackerClient
import dev.brahmkshatriya.echo.common.clients.TrackerMarkClient
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.Message
import dev.brahmkshatriya.echo.common.models.Radio
import dev.brahmkshatriya.echo.common.models.Streamable
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.common.models.TrackDetails
import dev.echodesktop.core.extensions.WholeList
import dev.echodesktop.core.extensions.WholeList.loadWhole
import dev.echodesktop.core.AppEvents
import dev.echodesktop.core.extensions.ExtensionCalls.get
import dev.echodesktop.core.extensions.ExtensionCalls.getAs
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import dev.echodesktop.core.extensions.ExtensionCalls.isClient
import dev.echodesktop.core.extensions.ExtensionManager
import dev.echodesktop.core.library.Favourites
import dev.echodesktop.core.security.SealedFiles
import dev.echodesktop.core.security.SecretCipher
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.core.telemetry.PlaybackProbe
import dev.echodesktop.core.telemetry.Telemetry
import dev.brahmkshatriya.echo.common.clients.TrackChapterClient
import dev.brahmkshatriya.echo.common.models.Chapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import dev.echodesktop.core.playback.mix.TrackMixConfig
import dev.echodesktop.core.playback.mix.TrackMixer
import org.slf4j.LoggerFactory
import java.io.File

/** What the UI needs to render the player. */
data class PlayerUiState(
    val items: List<QueueItem> = emptyList(),
    val index: Int = -1,
    /** The current track as returned by `loadTrack` (with streamables), when loaded. */
    val loadedTrack: Track? = null,
    val isLoading: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val liked: Boolean? = null,
    val radioLoading: Boolean = false,
    val sleepTimerEndsAt: Long? = null,
    val sleepAtEndOfTrack: Boolean = false,
    val serverIndex: Int = 0,
    val error: String? = null,
    /** Chapters of the current track (TrackChapterClient), sorted by start time. */
    val chapters: List<Chapter> = emptyList(),
    /** The current stream has a video track (shown in the full player when enabled). */
    val hasVideo: Boolean = false,
    /** The current stream is live (radio): the player shows "Live" instead of a duration. */
    val isLive: Boolean = false,
    /** "Next" can go somewhere: a following item, repeat all, or a radio from the current track. */
    val canNext: Boolean = false,
    /** Quality badge of the stream in use ("FLAC", "320 kbps", "Local"). */
    val streamLabel: String? = null,
    /** File or local address that the sound of the current track is read from. */
    val soundSource: String? = null,
    /** Where the current track starts, or starts again after a restart: its position until the engine plays it. */
    val resumeMs: Long = 0,
    /** TrackMix (endless radio from a track) is running / starting. */
    val trackMix: Boolean = false,
    val trackMixLoading: Boolean = false,
    /** Song that the station says it is playing. */
    val onAir: OnAirSong? = null,
    /** The station plays adverts, heard low. */
    val adBreak: AdBreak? = null,
) {
    val current: QueueItem? get() = items.getOrNull(index)

    /**
     * The current item is a radio station: nothing to sing along to, so no lyrics are offered. Before its stream is
     * known (loading, or a queue brought back by a restart), a track with neither artist nor duration is taken for one.
     */
    val isStation: Boolean
        get() = isLive || (soundSource == null && current?.track?.let { it.artists.isEmpty() && (it.duration ?: 0) <= 0 } == true)

    /**
     * The current item is a video of YouTube Music, as most tracks of its playlists are. Its cut may differ from the song
     * (introduction, scenes, live). Only its cover, a still picture of the video, and its missing album tell it from a song there.
     */
    val isVideoClip: Boolean
        get() = current?.track?.let(SongOfClip::isClip) == true

    /** No lyrics are looked for nor offered. */
    val noLyrics: Boolean get() = isStation

    /** What to show as playing: the current track, or the song on air, which has the cover of the station until its own is found. */
    val shown: Track? get() {
        val track = loadedTrack ?: current?.track ?: return null
        val song = onAir ?: return track
        return track.copy(title = song.title, artists = listOfNotNull(song.artist).map { Artist("", it) }, album = null, cover = song.cover ?: track.cover)
    }

    /** Line under the title: the artists, then the station when a song on air has taken its name's place. */
    val byline: String? get() = shown?.let { track ->
        listOfNotNull(track.artists.joinToString(", ") { it.name }.ifBlank { null }, current?.track?.title.takeIf { onAir != null }).joinToString(" · ")
    }

    /** Position to show: the one of [engine], or where playback will start while nothing is loaded. */
    fun positionMs(engine: EngineState): Long = if (engine.isIdle) resumeMs else engine.positionMs

    /** Chapter playing at [positionMs], if any. */
    fun chapterAt(positionMs: Long): Chapter? = chapters.lastOrNull { it.startTime <= positionMs }
}

/**
 * Desktop port of Echo's playback service: resolves tracks through extensions, drives the
 * [AudioEngine], and implements queue, shuffle, repeat, radio, error recovery, trackers,
 * sleep timer and queue persistence.
 */
class PlayerController(
    private val extensions: ExtensionManager,
    private val engine: AudioEngine,
    private val registry: StreamRegistry,
    private val settings: KeyValueStore,
    private val events: AppEvents,
    private val queueFile: File,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Encrypts the saved queue (tracks may carry extension tokens in request headers). */
    private val cipher: SecretCipher? = null,
    /** Favourites of the sources without likes of their own (radio stations). */
    private val favourites: Favourites? = null,
    /** Makes a second player, for what is heard in place of the adverts of a station. */
    secondEngine: (() -> AudioEngine?)? = null,
    /** Recognises the adverts of the stations that do not announce them. */
    advertEar: AdvertEar? = null,
) {
    private val log = LoggerFactory.getLogger(PlayerController::class.java)
    private val queue = PlayQueue()
    private val mutex = Mutex()

    /** One save at a time, state read included: an older state must not be written over a newer one. */
    private val saving = Mutex()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    val engineState get() = engine.state

    /**
     * Finds an already downloaded copy of a track (id of the extension playing it, track). When one exists it is
     * played instead of streaming, which also works offline.
     */
    var downloadedFile: (String, Track) -> File? = { _, _ -> null }

    /** Completes the song on air with what a music service knows of it (cover, spelling). */
    var songDetails: suspend (OnAirSong) -> OnAirSong = { it }

    /** Asks the source for the next song while the current one plays, so that it starts without waiting for the answers. */
    var preparesNext = false

    /** First results of a source (id of the extension, words): with it, the song of the album is played in place of its video. */
    var findSongs: (suspend (String, String) -> List<Track>)? = null
    private val songsOfClips = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<Track>>()

    /** What the source answered for a song that is not played yet. */
    private class Prepared(val uid: String, val preference: QualityPreference, val track: Track, val server: Streamable, val media: Streamable.Media, val at: Long)

    @Volatile private var prepared: Prepared? = null
    @Volatile private var preparing: Pair<String, Job>? = null

    private val adBreaks = AdBreaks(engine, settings, scope, secondEngine, ::insteadOfAdverts, ear = advertEar) { now -> _state.update { it.copy(adBreak = now) } }

    /** "These are adverts": lowers the station for a while, or brings its sound back. */
    fun toggleAdBreak() { if (_state.value.isStation) adBreaks.toggle() }

    /** Whether the button for [toggleAdBreak] is offered; a break that runs can always be ended. */
    val offersAdButton: Boolean get() = settings.getBoolean(AdBreaks.KEY_BUTTON) ?: true

    /** Songs played lately, or the other favourite stations, in any order. */
    private suspend fun insteadOfAdverts(answer: AdAnswer): List<AdFilling> {
        val playing = _state.value.current ?: return emptyList()
        fun QueueItem.isStation() = track.artists.isEmpty() && (track.duration ?: 0) <= 0
        val items = when (answer) {
            AdAnswer.Station -> withContext(Dispatchers.IO) { favourites?.of(playing.extensionId)?.value.orEmpty() }.map { QueueItem(playing.extensionId, it, null) }
                .filter { it.track.id != playing.track.id }
            else -> history.items.value.map { it.item }.filterNot { it.isStation() }.distinctBy { it.track.id }.take(RECENT_SONGS)
        }
        return items.shuffled().map { item -> AdFilling(item) { sourceOf(item) } }
    }

    /** What to open for [item], beside the queue. */
    private suspend fun sourceOf(item: QueueItem): EngineSource? {
        downloadedFile(item.extensionId, item.track)?.takeIf { it.isFile }?.let { return EngineSource(it.absolutePath) }
        val extension = musicExtension(item.extensionId) ?: return null
        val track = extension.getAs<TrackClient, Track> { loadTrack(item.track, false) }.getOrThrow()
        val server = StreamSelection.server(track.servers, currentQuality()) ?: return null
        val media = extension.getAs<TrackClient, Streamable.Media> { loadStreamableMedia(server, false) }.getOrThrow() as? Streamable.Media.Server ?: return null
        return runInterruptible(Dispatchers.IO) { SourceResolver.resolve(media, currentQuality(), registry) }.takeIf { !it.isVideo }
    }

    private var loadJob: Job? = null
    private var sleepJob: Job? = null
    private var markJob: Job? = null
    private var consecutiveErrors = 0
    private var lastErrorMessage: String? = null
    private var retriedUid: String? = null
    private var retries = 0
    @Volatile private var loadedAt = 0L
    /** Queue item playing from its downloaded copy, and the one whose copy failed (streamed instead). */
    private var localUid: String? = null
    private var avoidLocalUid: String? = null

    /** The queue item whose source the engine was last given: engine errors belong to it. */
    @Volatile private var engineItem: QueueItem? = null

    /** Address given to the engine for [engineItem] when it is live: titles of any other stream come too late. */
    @Volatile private var liveUrl: String? = null

    private val _liveSource = MutableStateFlow<EngineSource?>(null)

    /** What the engine plays when it is a station, for what listens to it (see [LiveSound]). */
    val liveSource: StateFlow<EngineSource?> = _liveSource.asStateFlow()

    /** Whether the last load was to play, or to stay paused. */
    @Volatile private var playAsked = false

    init {
        scope.launch { engine.events.collect(::onEngineEvent) }
        scope.launch { engine.streamTitle.collectLatest(::onStreamTitle) }
        // The heart of the player follows the ones of the lists.
        favourites?.let { own ->
            scope.launch {
                own.changes.collect { change ->
                    _state.update {
                        val playing = it.current?.extensionId == change.extensionId && it.current?.track?.id == change.trackId
                        if (playing && it.liked != null) it.copy(liked = change.favourite) else it
                    }
                }
            }
        }
        scope.launch {
            engine.state.distinctUntilChangedBy { it.isPaused }.collect { s ->
                if (_state.value.current != null) notifyTrackers { onPlayingStateChanged(details(), !s.isPaused) }
            }
        }
        scope.launch {
            // Chapters marked SKIP (intros, sponsors...) are jumped over automatically, once each.
            var skipped: Chapter? = null
            engine.state.collect { e ->
                val chapter = _state.value.chapterAt(e.positionMs) ?: return@collect
                if (chapter.skipType == Chapter.SkipType.SKIP && chapter != skipped && !e.isIdle) {
                    val end = chapter.endTime ?: _state.value.chapters.firstOrNull { it.startTime > chapter.startTime }?.startTime
                    skipped = chapter
                    if (end != null && end > e.positionMs) engine.seekTo(end)
                }
            }
        }
        scope.launch {
            // Periodic save of the position for "resume where I left".
            while (true) {
                delay(15_000)
                persist()
            }
        }
    }

    // ---- Queue commands -------------------------------------------------------------------

    fun play(extensionId: String, tracks: List<Track>, startIndex: Int = 0, context: EchoMediaItem? = null, shuffle: Boolean = false) =
        command {
            endTrackMix()
            queueEvent("replace", tracks, context) { queue.set(tracks.map { QueueItem(extensionId, it, context) }, startIndex, shuffle) }
            publish()
            startCurrent(0, true, "play")
        }

    fun addNext(extensionId: String, tracks: List<Track>, context: EchoMediaItem? = null) = command {
        val wasEmpty = queue.items.isEmpty()
        queueEvent("add_next", tracks, context) { queue.addNext(tracks.map { QueueItem(extensionId, it, context) }) }
        publish()
        if (wasEmpty) startCurrent(0, true, "play")
    }

    fun addToQueue(extensionId: String, tracks: List<Track>, context: EchoMediaItem? = null) = command {
        val wasEmpty = queue.items.isEmpty()
        queueEvent("add_last", tracks, context) { queue.addLast(tracks.map { QueueItem(extensionId, it, context) }) }
        publish()
        if (wasEmpty) startCurrent(0, true, "play")
    }

    fun remove(position: Int) = command {
        val wasCurrent = position == queue.index
        queueEvent("remove", listOfNotNull(queue.items.getOrNull(position)?.track), from = position) { queue.remove(position) }
        publish()
        if (wasCurrent) if (queue.current != null) startCurrent(0, !engine.state.value.isPaused, "removed") else { stopEngine("removed"); forgetTrack() }
    }

    fun move(from: Int, to: Int) = command {
        queueEvent("move", listOfNotNull(queue.items.getOrNull(from)?.track), from = from, to = to) { queue.move(from, to) }
        publish()
    }

    fun clear() = command { endTrackMix(); queueEvent("clear") { queue.clear() }; stopEngine("cleared"); publish(); forgetTrack() }

    /** What was known of the song that is no longer there: its error, its heart, its chapters. */
    private fun forgetTrack() {
        if (queue.current != null) return
        _state.update { it.copy(isLoading = false, resumeMs = 0, error = null, liked = null, chapters = emptyList(), hasVideo = false, isLive = false, streamLabel = null, soundSource = null, onAir = null) }
    }

    fun jumpTo(position: Int) = command {
        val from = queue.index
        if (queue.jumpTo(position)) {
            queueEvent("jump", listOfNotNull(queue.current?.track), from = from, to = position) {}
            publish()
            startCurrent(0, true, "jump")
        }
    }

    fun next() = commandEvent("next").let {
        command { log.debug("User: next"); noteTrackMixSkip(); advance(auto = false) }
    }

    fun previous() = commandEvent("previous").let {
        command {
            log.debug("User: previous")
            // A live stream has no start to go back to: always the station before.
            if (engine.state.value.positionMs > RESTART_THRESHOLD_MS && !_state.value.isStation) {
                restartTrack()
            } else {
                queue.previousIndex()?.let { queue.jumpTo(it); publish(); startCurrent(0, true, "previous") } ?: restartTrack()
            }
        }
    }

    private fun restartTrack() {
        probe.seek(engine.state.value.positionMs, 0)
        engine.seekTo(0)
    }

    fun togglePlay() {
        val s = engine.state.value
        log.debug("User: play/pause (paused={}, idle={})", s.isPaused, s.isIdle)
        commandEvent(if (s.isPaused || s.isIdle) "play" else "pause")
        if (s.isIdle) {
            // Nothing is loaded: unpausing the engine alone would show "playing" without any sound.
            if (_state.value.current != null) command { startCurrent(_state.value.resumeMs, true, "resume") }
        } else if (s.isPaused) engine.play() else engine.pause()
    }

    /** Pauses if playing (window closed with "stop when the window is closed"). */
    fun pause() {
        if (engine.state.value.isPaused) return
        commandEvent("pause")
        engine.pause()
    }

    /** A media key or a button of the operating system media controls. */
    fun onRemoteCommand(command: RemoteCommand) = Telemetry.from("media_key") { remoteCommand(command) }

    private fun remoteCommand(command: RemoteCommand) = when (command) {
        RemoteCommand.Play -> if (engine.state.value.let { it.isPaused || it.isIdle }) togglePlay() else Unit
        RemoteCommand.Pause, RemoteCommand.Stop -> pause()
        RemoteCommand.Next -> { next(); Unit }
        RemoteCommand.Previous -> { previous(); Unit }
    }

    fun seekTo(ms: Long) {
        log.debug("User: seek to {} ms", ms)
        commandEvent("seek", ms)
        probe.seek(engine.state.value.positionMs, ms)
        // Nothing loaded yet (restored queue): playback will start there.
        if (engine.state.value.isIdle) _state.update { it.copy(resumeMs = ms) } else engine.seekTo(ms)
    }

    /** Native window that receives the video of the current stream, or null to stop drawing video. */
    fun setVideoWindow(handle: Long?) = engine.setVideoWindow(handle)
    fun setShuffle(enabled: Boolean) = commandEvent("shuffle", enabled).let {
        command { log.debug("User: shuffle {}", enabled); queue.setShuffle(enabled); publish() }
    }

    fun setRepeat(mode: RepeatMode) = commandEvent("repeat", mode.name).let {
        command {
            log.debug("User: repeat {}", mode)
            // A running mix keeps adding tracks, so the end of the queue would never come: looping ends it.
            if (mode == RepeatMode.All) endTrackMix()
            queue.repeat = mode
            publish()
        }
    }

    fun changeServer(index: Int) = command {
        _state.update { it.copy(serverIndex = index) }
        startCurrent(engine.state.value.positionMs, !engine.state.value.isPaused, "server", keepServer = true)
    }

    // ---- Radio ------------------------------------------------------------------------------

    fun startRadio(extensionId: String, item: EchoMediaItem, context: EchoMediaItem? = null) = scope.launch {
        commandEvent("radio", item.title)
        val tracks = loadRadio(extensionId, item, context) ?: return@launch
        if (tracks.isEmpty()) {
            log.warn("Radio without a track from {}", extensionId)
            events.messages.emit(Message("Nothing here yet"))
            return@launch
        }
        play(extensionId, tracks, 0, item)
    }

    private suspend fun loadRadio(extensionId: String, item: EchoMediaItem, context: EchoMediaItem?): List<Track>? {
        val extension = musicExtension(extensionId) ?: return null
        _state.update { it.copy(radioLoading = true) }
        val result = extension.getAs<RadioClient, List<Track>> {
            // A radio is played as it is: not every extension can make one from another one.
            val radio = item as? Radio ?: radio(item, context)
            loadTracks(loadRadio(radio)).loadWhole(WholeList.MAX_MIX)
        }
        _state.update { it.copy(radioLoading = false) }
        return result.getOrElse { events.errors.emit(it); null }
    }

    // ---- TrackMix -----------------------------------------------------------------------------

    /** Endless mix engine (see docs/TRACKMIX.md). The app adds the local library as a provider. */
    val trackMixer = TrackMixer(
        musicExtensions = { extensions.music.value },
        history = { history.items.value },
        config = { TrackMixConfig(preferLocal = settings.getBoolean(KEY_PREFER_DOWNLOADS) != false) },
    )
    private var trackMixJob: Job? = null

    /** Starts a TrackMix from the current track, or stops the running one. */
    fun toggleTrackMix() {
        val s = _state.value
        commandEvent("trackmix", !(s.trackMix || s.trackMixLoading))
        if (s.trackMix || s.trackMixLoading) {
            log.debug("User: TrackMix off")
            trackMixJob?.cancel()
            endTrackMix()
            return
        }
        val seed = s.current ?: return
        log.debug("User: TrackMix from {}", seed.track.id)
        trackMixJob?.cancel()
        _state.update { it.copy(trackMixLoading = true) }
        val seedTrack = s.loadedTrack?.takeIf { it.id == seed.track.id } ?: seed.track
        val started = System.nanoTime()
        trackMixJob = scope.launch {
            val batch = try {
                trackMixer.start(seed.copy(track = seedTrack))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("TrackMix failed to start", e)
                emptyList()
            }
            trackMixEvent("start", batch, started, seedTrack)
            if (batch.isEmpty()) {
                trackMixer.stop()
                _state.update { it.copy(trackMixLoading = false, trackMix = false) }
                events.errors.emit(IllegalStateException("TrackMix: no similar track found"))
                return@launch
            }
            command {
                if (!trackMixer.isActive) return@command
                queue.repeat = RepeatMode.Off
                queue.replaceUpcoming(batch)
                publish()
                // After the queue: whoever sees the mix running also sees its tracks.
                _state.update { it.copy(trackMixLoading = false, trackMix = true) }
                // Nothing was playing (or the seed was the last track and ended): start the mix.
                if (engine.state.value.isIdle) startCurrent(0, true, "trackmix")
            }
        }
    }

    /** Ends the mix (new queue, cleared queue, user toggle). The queued tracks stay. */
    private fun endTrackMix() {
        if (!trackMixer.isActive && !_state.value.trackMix && !_state.value.trackMixLoading) return
        trackMixJob?.cancel()
        trackMixer.stop()
        _state.update { it.copy(trackMix = false, trackMixLoading = false) }
    }

    /** A mix track skipped before the threshold is negative feedback for the next picks. */
    private fun noteTrackMixSkip() {
        val current = queue.current ?: return
        if (trackMixer.isMixItem(current.uid) && engine.state.value.positionMs < TrackMixConfig().skipThresholdMs) {
            trackMixer.onSkipped(current)
        }
    }

    /** Keeps a few mix tracks ahead of the current one (endless radio). */
    private fun refillTrackMix() {
        if (!trackMixer.isActive || trackMixJob?.isActive == true) return
        val upcoming = queue.items.drop(queue.index + 1).count { trackMixer.isMixItem(it.uid) }
        if (upcoming >= TrackMixer.REFILL_AT) return
        val started = System.nanoTime()
        trackMixJob = scope.launch {
            val more = runCatching { trackMixer.refill() }.onFailure {
                if (it is CancellationException) throw it
                log.warn("TrackMix refill failed", it)
            }
                .getOrNull().orEmpty()
            trackMixEvent("refill", more, started, queue.current?.track)
            if (more.isEmpty()) return@launch
            command {
                if (!trackMixer.isActive) return@command
                queue.addLast(more)
                publish()
            }
        }
    }

    // ---- Like ---------------------------------------------------------------------------------

    fun toggleLike() = scope.launch {
        val item = _state.value.current ?: return@launch
        val extension = musicExtension(item.extensionId) ?: return@launch
        val target = !(_state.value.liked ?: false)
        val result = if (favourites != null && !extension.isClient<LikeClient>()) {
            withContext(Dispatchers.IO) { runCatching { favourites.set(item.extensionId, item.track, target) } }
        } else {
            extension.getAs<LikeClient, Unit> { likeItem(_state.value.loadedTrack ?: item.track, target) }
        }
        result
            .onSuccess {
                _state.update { it.copy(liked = target) }
                Telemetry.preference("like", target, item.extensionId, item.track)
            }
            .onFailure { events.errors.emit(it) }
    }

    /** Null when it is not known: no heart is shown. */
    private suspend fun isLiked(extension: MusicExtension, track: Track): Boolean? {
        if (favourites == null || extension.isClient<LikeClient>()) return extension.getIf<LikeClient, Boolean> { isItemLiked(track) }.getOrNull()
        return withContext(Dispatchers.IO) { runCatching { favourites.contains(extension.id, track.id) } }
            .onFailure { log.warn("Cannot read the favourites of {}", extension.id, it) }.getOrNull()
    }

    // ---- Sleep timer ----------------------------------------------------------------------------

    fun setSleepTimer(durationMs: Long?) {
        commandEvent("sleep_timer", durationMs ?: 0)
        sleepJob?.cancel()
        if (durationMs == null || durationMs <= 0) {
            _state.update { it.copy(sleepTimerEndsAt = null, sleepAtEndOfTrack = false) }
            return
        }
        val endsAt = clock() + durationMs
        _state.update { it.copy(sleepTimerEndsAt = endsAt, sleepAtEndOfTrack = false) }
        sleepJob = scope.launch {
            delay(durationMs)
            Telemetry.from("sleep_timer") { commandEvent("pause") }
            engine.pause()
            _state.update { it.copy(sleepTimerEndsAt = null) }
        }
    }

    fun sleepAtEndOfTrack() {
        commandEvent("sleep_at_end_of_track")
        sleepJob?.cancel()
        _state.update { it.copy(sleepTimerEndsAt = null, sleepAtEndOfTrack = true) }
    }

    // ---- Internals ------------------------------------------------------------------------------

    private val probe: PlaybackProbe get() = Telemetry.backend?.playback ?: PlaybackProbe.None

    /** Where the command being applied came from; written and read under [mutex]. */
    private var commandOrigin = "ui"

    private fun commandEvent(command: String, value: Any? = null) = Telemetry.event("playback.command") {
        this["command"] = command
        this["value"] = value
        this["position_ms"] = _state.value.positionMs(engine.state.value)
    }

    /** Applies [change] to the queue and records what it did. */
    private inline fun queueEvent(
        operation: String, tracks: List<Track> = emptyList(), context: EchoMediaItem? = null, from: Int? = null, to: Int? = null, change: () -> Unit,
    ) {
        val before = queue.items.size
        change()
        Telemetry.event("queue.changed") {
            queueOpId = java.util.UUID.randomUUID().toString()
            this["operation"] = operation
            this["before"] = before
            this["after"] = queue.items.size
            this["index"] = queue.index
            this["from"] = from
            this["to"] = to
            this["added"] = tracks.size
            this["context_type"] = context?.let { it::class.simpleName }
            this["context_title"] = context?.title
            this["titles"] = tracks.take(MAX_TITLES).map { it.title }
        }
    }

    private fun trackMixEvent(operation: String, batch: List<QueueItem>, startedNanos: Long, seed: Track?) = Telemetry.event("trackmix.batch") {
        durationMs = (System.nanoTime() - startedNanos) / 1_000_000
        ok = batch.isNotEmpty()
        this["operation"] = operation
        this["seed"] = seed?.title
        this["added"] = batch.size
        this["titles"] = batch.map { "${it.extensionId}: ${it.track.title}" }
    }

    private fun command(block: suspend () -> Unit) {
        val origin = Telemetry.origin
        scope.launch {
            try {
                mutex.withLock { commandOrigin = origin; block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.error("Player command failed", e)
                events.errors.emit(e)
            }
        }
    }

    /** Applies a state change from a track load only while that track is still the current one. */
    private inline fun setFor(item: QueueItem, crossinline transform: (PlayerUiState) -> PlayerUiState) =
        _state.update { if (it.current?.uid == item.uid) transform(it) else it }

    private fun publish() {
        val items = queue.items
        val index = queue.index
        val currentId = queue.current?.track?.id
        _state.update {
            it.copy(
                items = items, index = index, shuffle = queue.isShuffled, repeat = queue.repeat,
                canNext = queue.nextIndex() != null || queue.current?.let(::radioCanContinue) == true,
                loadedTrack = it.loadedTrack.takeIf { t -> t?.id == currentId },
                resumeMs = if (it.current?.uid == queue.current?.uid) it.resumeMs else 0,
            )
        }
        scope.launch { persist() }
    }

    private fun stopEngine(reason: String) {
        loadJob?.cancel()
        probe.stopped(reason)
        adBreaks.reset()
        _liveSource.value = null
        engine.stop()
        engine.pause()
        registry.clear()
    }

    private suspend fun musicExtension(id: String): MusicExtension? =
        extensions.music.value.find { it.id == id } ?: run {
            events.errors.emit(IllegalStateException("The extension '$id' is disabled or not installed"))
            null
        }

    private fun startCurrent(startMs: Long, play: Boolean, why: String, keepServer: Boolean = false) {
        loadJob?.cancel()
        markJob?.cancel()
        val item = queue.current ?: return
        val queued = item
        val probe = probe
        probe.requested(item, why, startMs, play, commandOrigin)
        playAsked = play
        if (!keepServer) _state.update { it.copy(serverIndex = 0) }
        _state.update { it.copy(isLoading = true, resumeMs = startMs, error = null, liked = null, chapters = emptyList(), hasVideo = false, isLive = false, streamLabel = null, soundSource = null, onAir = null) }
        liveUrl = null
        _liveSource.value = null
        adBreaks.reset()
        loadJob = scope.launch {
            try {
                val local = if (settings.getBoolean(KEY_PREFER_DOWNLOADS) != false && item.uid != avoidLocalUid) {
                    runCatching { downloadedFile(item.extensionId, item.track) }.getOrNull()?.takeIf { it.isFile && it.canRead() }
                } else null
                if (local != null) {
                    log.info("Playing the downloaded copy of {}", item.track.id)
                    localUid = item.uid
                    engineItem = item
                    val source = EngineSource(local.absolutePath, label = "Local")
                    engine.load(source, startMs, play)
                    probe.loading(item, item.track, source, "download", mapOf("size_bytes" to local.length()))
                    setFor(item) { it.copy(loadedTrack = item.track, isLoading = false, soundSource = local.absolutePath, streamLabel = ("Local " + local.extension.uppercase()).trim()) }
                    onTrackStarted(item, item.track)
                    return@launch
                }
                if (localUid == item.uid) localUid = null
                val extension = musicExtension(item.extensionId) ?: return@launch
                val item = songInstead(queued)
                val preference = currentQuality()
                val ready = if (why == "retry") null else takePrepared(item, preference)
                val track = ready?.track ?: extension.getAs<TrackClient, Track> { loadTrack(item.track, false) }.getOrThrow()
                probe.resolved(item, track)
                if (track.isPlayable != Track.Playable.Yes) {
                    throw SourceResolver.UnsupportedStreamException(playableMessage(track.isPlayable))
                }
                val servers = track.servers
                val server = ready?.server ?: servers.getOrNull(_state.value.serverIndex)
                    ?: StreamSelection.server(servers, preference)
                    ?: throw SourceResolver.UnsupportedStreamException("No stream available for this track")
                val media = ready?.media ?: extension.getAs<TrackClient, Streamable.Media> { loadStreamableMedia(server, false) }.getOrThrow()
                val serverMedia = media as? Streamable.Media.Server
                    ?: throw SourceResolver.UnsupportedStreamException("Unexpected stream type")
                // Some extensions only give the length in their lists, and some not even in the results of a search.
                val lengthKnown = (track.duration ?: item.track.duration) != null
                val source = runInterruptible(Dispatchers.IO) {
                    SourceResolver.resolve(
                        serverMedia, preference, registry, lengthKnown = lengthKnown,
                        cacheKey = "${item.extensionId}|${track.id}|${server.id}|${server.quality}",
                    )
                }
                val subtitles = track.subtitles.mapNotNull { sub ->
                    extension.getAs<TrackClient, Streamable.Media> { loadStreamableMedia(sub, false) }.getOrNull()
                        as? Streamable.Media.Subtitle
                }.map { it.url }.filter { runCatching { SourceResolver.validateUrl(it) }.isSuccess }
                engineItem = item
                liveUrl = source.url.takeIf { source.isLive }
                _liveSource.value = source.takeIf { it.isLive }
                loadedAt = System.nanoTime()
                engine.load(source.copy(subtitles = subtitles), startMs, play)
                if (source.isLive) adBreaks.listen(source)
                val mode = when {
                    source.isLive -> "live"
                    "://" in source.url -> "stream"
                    else -> "local"
                }
                // The address given by the extension, not the one of the local proxy.
                val address = (serverMedia.sources.firstOrNull() as? Streamable.Source.Http)?.request?.url ?: source.url
                probe.loading(item, track, source.copy(url = address), mode, mapOf(
                    "preferred_quality" to preference.key,
                    "offered_qualities" to serverMedia.sources.map { it.title ?: it.quality.toString() },
                    "chosen_quality" to source.label,
                    "server" to (server.title ?: server.quality.toString()),
                    "servers" to servers.size,
                ))
                setFor(item) { it.copy(hasVideo = source.isVideo, isLive = source.isLive, streamLabel = source.label, soundSource = source.externalAudio.firstOrNull() ?: source.url) }
                setFor(item) { it.copy(loadedTrack = track, isLoading = false, serverIndex = servers.indexOf(server).coerceAtLeast(0)) }
                val liked = isLiked(extension, item.track.takeIf { it.id == track.id } ?: track)
                setFor(item) { it.copy(liked = liked) }
                val chapters = extension.getIf<TrackChapterClient, List<Chapter>> { getChapters(track) }.getOrNull().orEmpty()
                setFor(item) { it.copy(chapters = Chapters.sanitize(chapters)) }
                onTrackStarted(item, track)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A quick skip cancels this load; some extensions turn the interruption into their own
                // error ("Song not available"). A load that is no longer current must stay silent.
                if (!isActive || queue.current?.uid != item.uid) {
                    log.debug("Ignoring the failure of a superseded load of {}: {}", item.track.id, e.message)
                    return@launch
                }
                onLoadFailure(item, e)
            }
        }
    }

    /** [item] with the song of the album when it is a video that has one; it takes its place in the queue. */
    private suspend fun songInstead(item: QueueItem): QueueItem {
        val find = findSongs ?: return item
        if (!SongOfClip.isClip(item.track)) return item
        val key = "${item.extensionId}\n${item.track.id}"
        val known = songsOfClips[key] ?: try {
            withTimeoutOrNull(SONG_SEARCH_MS) { java.util.Optional.ofNullable(SongOfClip.choose(item.track, find(item.extensionId, SongOfClip.query(item.track)))) }
                ?.also { songsOfClips[key] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.info("The song of a video was not looked for: {}", e.message)
            null
        }
        val song = known?.orElse(null)
        log.info("Video {} of {} ms: {}", item.track.id, item.track.duration, if (song == null) "no song of an album found" else "song ${song.id} of ${song.duration} ms played instead")
        if (song == null) return item
        val changed = item.copy(track = song)
        mutex.withLock {
            queue.replace(changed)
            publish()
        }
        return changed
    }

    /** Waits for the answers that are on their way: asking again would take longer. */
    private suspend fun takePrepared(item: QueueItem, preference: QualityPreference): Prepared? {
        preparing?.takeIf { it.first == item.uid }?.second?.join()
        val found = prepared?.takeIf { it.uid == item.uid } ?: return null
        prepared = null
        return found.takeIf { it.preference == preference && System.nanoTime() - it.at < PREPARED_FOR_NS }
    }

    private fun prepareNext() {
        if (!preparesNext) return
        scope.launch {
            delay(PREPARE_AFTER_MS)
            val item = mutex.withLock { queue.nextIndex()?.let(queue.items::getOrNull) } ?: return@launch
            val upcoming = item
            if (item.uid == queue.current?.uid || prepared?.uid == item.uid || preparing?.let { it.first == item.uid && it.second.isActive } == true) return@launch
            preparing?.second?.cancel()
            preparing = item.uid to scope.launch {
                try {
                    if (settings.getBoolean(KEY_PREFER_DOWNLOADS) != false && runCatching { downloadedFile(item.extensionId, item.track) }.getOrNull()?.isFile == true) return@launch
                    val extension = extensions.music.value.find { it.id == item.extensionId } ?: return@launch
                    val item = songInstead(upcoming)
                    val preference = currentQuality()
                    val track = extension.getAs<TrackClient, Track> { loadTrack(item.track, false) }.getOrThrow()
                    if (track.isPlayable != Track.Playable.Yes) return@launch
                    val server = StreamSelection.server(track.servers, preference) ?: return@launch
                    val media = extension.getAs<TrackClient, Streamable.Media> { loadStreamableMedia(server, false) }.getOrThrow()
                    prepared = Prepared(item.uid, preference, track, server, media, System.nanoTime())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.debug("The next song cannot be prepared: {}", e.message) // Told, if it lasts, when the song is played.
                }
            }
        }
    }

    private fun currentQuality(): QualityPreference = QualityPreference.from(
        if (events.network.value == dev.brahmkshatriya.echo.common.models.NetworkConnection.Unmetered) {
            settings.getString(KEY_UNMETERED_QUALITY)?.takeIf { it != "off" } ?: settings.getString(KEY_QUALITY)
        } else {
            settings.getString(KEY_QUALITY)
        },
    )

    private fun playableMessage(playable: Track.Playable) = when (playable) {
        Track.Playable.RegionLocked -> "This track is not available in your region"
        Track.Playable.Unreleased -> "This track is not released yet"
        is Track.Playable.No -> playable.reason
        Track.Playable.Yes -> "Playable"
    }

    private suspend fun onLoadFailure(item: QueueItem, error: Throwable) {
        log.warn("Cannot play {}: {}", item.track.title, error.message)
        setFor(item) { it.copy(isLoading = false, error = error.message) }
        handleError(item, error.message ?: error.javaClass.simpleName, error)
    }

    /**
     * How many times a failed item is tried again. An address refused at once (YouTube does so to a good part of those it gives)
     * is worth asking for several times, since each try gets another one. A stream in an unknown format is not, but the track may have others.
     */
    private fun retriesFor(error: Throwable?, unreadable: Boolean): Int {
        val refusedAtOnce = error == null && !_state.value.isLive && System.nanoTime() - loadedAt < REFUSED_AT_ONCE_NS
        return when {
            unreadable -> (_state.value.loadedTrack?.servers?.size ?: 1).coerceIn(2, MAX_ADDRESSES) - 1
            refusedAtOnce -> MAX_ADDRESSES - 1
            else -> 1
        }
    }

    private fun retryCurrent(item: QueueItem, play: Boolean, otherServer: Boolean) {
        val servers = _state.value.loadedTrack?.servers?.size ?: 0
        if (otherServer && servers > 1) _state.update { it.copy(serverIndex = (it.serverIndex + 1) % servers) }
        startCurrent(stoppedAt(item), play, "retry", keepServer = otherServer)
    }

    /** Retried as [retriesFor] says, then skipped; stop after [MAX_CONSECUTIVE_ERRORS] identical errors. */
    private suspend fun handleError(item: QueueItem, message: String, error: Throwable?, unreadable: Boolean = false) {
        val stage = if (error == null) "playback" else "resolve"
        if (retriedUid != item.uid) retries = 0
        if (retries < retriesFor(error, unreadable) && error !is SourceResolver.UnsupportedStreamException) {
            // First failure: retried silently (a stream link that expired while Echo was closed, or
            // a load cut short by quick next/previous clicks, plays fine on the retry). The user is
            // only told when the retry fails too.
            log.info("Retrying {} after: {}", item.track.title, message)
            probe.error(item, stage, message, error, "retry")
            retriedUid = item.uid
            retries++
            // It was found but does not play: what was kept of it on disk may be damaged.
            if (error == null) registry.forget()
            val otherServer = unreadable && localUid != item.uid
            if (localUid == item.uid) {
                // The downloaded copy does not play (unreadable or damaged file): stream it instead.
                log.warn("Downloaded copy of {} failed, streaming it instead", item.track.id)
                avoidLocalUid = item.uid
            }
            // Reloaded where it stopped, and still paused if it was (a stream cut short during a pause).
            // Nothing reached the engine when the address itself was refused: it does not know what was asked.
            val play = if (error != null) playAsked else !engine.state.value.isPaused
            if (retries > 1) delay(RETRY_PAUSE_MS * (retries - 1))
            mutex.withLock { if (queue.current?.uid == item.uid) retryCurrent(item, play, otherServer) }
            return
        }
        // Shown under the title: the play button no longer spins on a track that cannot play.
        setFor(item) { it.copy(isLoading = false, error = message) }
        events.fail(error ?: Exception(message), AppEvents.Subject.Item(item.extensionId, item.track))
        consecutiveErrors = if (message == lastErrorMessage) consecutiveErrors + 1 else 1
        lastErrorMessage = message
        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
            log.warn("Stopping after {} identical errors", consecutiveErrors)
            consecutiveErrors = 0
            probe.error(item, stage, message, error, "stop")
            probe.stopped("error")
            engine.pause()
            return
        }
        probe.error(item, stage, message, error, "skip")
        mutex.withLock {
            if (queue.current?.uid == item.uid) {
                advance(auto = false, why = "error")
                // Still on the failed track (end of the queue): nothing plays any more.
                if (queue.current?.uid == item.uid) {
                    probe.stopped("error")
                    engine.pause()
                }
            }
        }
    }

    private suspend fun onEngineEvent(event: EngineEvent) {
        if (event == EngineEvent.Ended && endedEarly()) return
        when (event) {
            EngineEvent.Loaded -> {
                // Now that it can be heard: a song that fails to load was never listened to.
                // The queued track (not the loaded one, whose streamables may carry session tokens).
                engineItem?.let { item -> runCatching { history.add(item, clock()) }.onFailure { log.warn("Cannot record the history", it) } }
                readFormat()
                prepareNext()
            }
            EngineEvent.Ended -> mutex.withLock {
                consecutiveErrors = 0
                commandOrigin = "auto"
                probe.ended()
                queue.current?.let { trackMixer.onCompleted(it) }
                if (_state.value.sleepAtEndOfTrack) {
                    _state.update { it.copy(sleepAtEndOfTrack = false) }
                    queue.takeNextAfterEnd()?.let { queue.jumpTo(it); publish(); startCurrent(0, false, "auto") } ?: engine.pause()
                } else {
                    advance(auto = true)
                }
            }
            is EngineEvent.Error -> {
                // An error is only acted on for the track that is still current: a late error of
                // the previous one must not retry or skip the track the user has just picked.
                val item = engineItem
                if (item == null || queue.current?.uid != item.uid) {
                    log.debug("Ignoring an engine error of a track that is no longer current: {}", event.message)
                } else {
                    // A station with several streams goes on with the next one.
                    val others = _state.value.run { isStation && (loadedTrack?.servers?.size ?: 0) > 1 }
                    handleError(item, event.message, null, event.unreadable || others)
                }
            }
        }
    }

    /**
     * A stream cut short (connection dropped, or a seek the server could not serve) reads as the
     * end of the file, and moving on skipped the track, during a pause too. When the track's own
     * duration says it is far from over, it is treated as a load error: reloaded where it stopped.
     */
    private suspend fun endedEarly(): Boolean {
        val item = queue.current ?: return false
        if (engineItem?.uid != item.uid || _state.value.isLive) return false
        val expected = (_state.value.loadedTrack?.takeIf { it.id == item.track.id } ?: item.track).duration ?: return false
        val position = engine.state.value.positionMs
        if (expected - position <= EARLY_END_MS) {
            log.info("Track ended: {}", item.track.id)
            return false
        }
        log.warn("Track {} ended early at {} ms of {} ms", item.track.id, position, expected)
        handleError(item, "Stream ended early", null)
        return true
    }

    private suspend fun advance(auto: Boolean, why: String = if (auto) "auto" else "next") {
        val next = if (auto) queue.takeNextAfterEnd() else queue.nextIndex()
        if (next != null) {
            queue.jumpTo(next)
            publish()
            startCurrent(0, true, why)
            return
        }
        val current = queue.current
        // End of the queue: a radio from the current track continues, for "next" as well as at the end.
        if (current != null && radioCanContinue(current)) {
            val tracks = loadRadio(current.extensionId, _state.value.loadedTrack ?: current.track, current.context)
                ?.filter { t -> queue.items.none { it.track.id == t.id } }
            if (!tracks.isNullOrEmpty()) {
                queueEvent("radio", tracks, current.context) { queue.addLast(tracks.map { QueueItem(current.extensionId, it, current.context) }) }
                queue.jumpTo(queue.index + 1)
                publish()
                startCurrent(0, true, why)
                return
            }
        }
        // Nothing after this track: "next" does nothing (the button is greyed out) instead of restarting it.
        if (auto) engine.pause() else log.debug("Next: end of the queue, nothing to play")
    }

    private fun radioCanContinue(item: QueueItem) = settings.getBoolean(KEY_AUTO_RADIO) != false && item.track.isRadioSupported

    // ---- Trackers ---------------------------------------------------------------------------------

    private fun details(): TrackDetails? {
        val item = _state.value.current ?: return null
        val s = engine.state.value
        return TrackDetails(item.extensionId, _state.value.loadedTrack ?: item.track, item.context, s.positionMs, s.durationMs)
    }

    private fun notifyTrackers(block: suspend TrackerClient.() -> Unit) {
        scope.launch {
            extensions.tracker.value.filter { it.isEnabled }.forEach { tracker ->
                tracker.get { (this as? TrackerClient)?.block() }.onFailure { log.warn("Tracker {} failed", tracker.id, it) }
            }
            // Music extensions may also implement TrackerClient (e.g. to report plays).
            val current = _state.value.current ?: return@launch
            extensions.music.value.find { it.id == current.extensionId }
                ?.getIf<TrackerClient, Unit> { block() }
        }
    }

    private var formatJob: Job? = null

    /** Reads the real decoded format (codec, bitrate) shortly after a stream starts, for the quality badge. */
    private fun readFormat() {
        formatJob?.cancel()
        val uid = _state.value.current?.uid ?: return
        formatJob = scope.launch {
            // The bitrate is only known once some audio has been decoded; retry once for slow starts.
            for (wait in longArrayOf(1_500, 4_000)) {
                delay(wait)
                // A silent beginning takes almost no data: that is not the quality of the track.
                val format = runCatching { engine.audioFormat() }.getOrNull()?.let { f -> f.copy(bitrateBps = f.bitrateBps?.takeIf { it >= LOWEST_BITRATE }) } ?: continue
                val label = format.label() ?: continue
                log.debug("Decoded format: {} ({} bps, {} Hz)", format.codec, format.bitrateBps, format.sampleRateHz)
                _state.value.current?.takeIf { it.uid == uid }?.let { probe.format(it, format.codec, format.bitrateBps, format.sampleRateHz) }
                _state.update { if (it.current?.uid == uid) it.copy(streamLabel = label) else it }
                if (format.bitrateBps != null || label.startsWith("FLAC")) return@launch
            }
        }
    }

    /** Output level 0..1 for the waveform visualizer, when enabled in the audio effects. */
    fun level(): Float? = runCatching { engine.level() }.getOrNull()

    /** Engine details for the resource monitor (see [AudioEngine.diagnostics]). */
    fun engineDiagnostics(): List<Pair<String, String>> = runCatching { engine.diagnostics() }.getOrDefault(emptyList())

    /** Raw engine readings for the debug telemetry (see [AudioEngine.properties]). */
    fun engineProperties(): Map<String, String> = engine.properties()

    /** Download rate of the engine's own connections, for the resource monitor. */
    fun engineNetworkRate(): Long? = runCatching { engine.networkRate() }.getOrNull()

    /** Songs that the stations announced, saved next to the listening history. */
    val heard = HeardSongs(File(queueFile.absoluteFile.parentFile, "heard.json"))

    private suspend fun onStreamTitle(title: StreamTitle?) {
        val item = engineItem ?: return
        if (title != null && title.source != liveUrl) return
        val sign = title?.let { AdSign.of(it.text) }
        val announced = title?.takeIf { sign == null }?.let { OnAirSong.parse(it.text, listOf(item.track.title, it.station)) }
        val song = announced?.let { heard.known(it.text) ?: it }
        if (title != null) log.debug("The station announces {}", when { sign != null -> "adverts"; song == null -> "nothing usable"; song.artist == null -> "a text without an artist"; else -> "a song" })
        if (title != null) adBreaks.onTitle(sign, song)
        setFor(item) { it.copy(onAir = song) }
        // Without an artist it may be the name of a programme: shown, but not kept as a song.
        if (song?.artist == null) return
        heard.add(song, item, clock())
        if (song.cover != null) return
        // A newer title cancels this search.
        val complete = try {
            songDetails(song)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.debug("Nothing more is known of the song on air: {}", e.toString())
            return
        }
        heard.complete(complete)
        setFor(item) { if (it.onAir?.text == complete.text) it.copy(onAir = complete) else it }
    }

    /** Listening history (the "History" page), saved next to the queue. */
    val history = PlayHistory(File(queueFile.absoluteFile.parentFile, "history.json"))

    private fun onTrackStarted(item: QueueItem, track: Track) {
        refillTrackMix()
        log.info("Track started: {} [{}] from {}", track.title, track.id, item.extensionId)
        val details = TrackDetails(item.extensionId, track, item.context, 0, track.duration)
        notifyTrackers { onTrackChanged(details) }
        markJob = scope.launch {
            extensions.tracker.value.filter { it.isEnabled }.forEach { tracker ->
                launch {
                    tracker.getIf<TrackerMarkClient, Unit> {
                        val threshold = getMarkAsPlayedDuration(details) ?: return@getIf
                        waitForPlayedTime(threshold)
                        onMarkAsPlayed(details())
                    }
                }
            }
        }
    }

    /** Suspends until [threshold] ms of actual (unpaused) playback have elapsed. */
    private suspend fun waitForPlayedTime(threshold: Long) {
        var played = 0L
        while (played < threshold) {
            delay(TICK_MS)
            if (!engine.state.value.isPaused && !engine.state.value.isBuffering) played += TICK_MS
        }
    }

    private fun TrackerMarkClient.detailsOrThrow() = details() ?: error("no track")
    private suspend fun TrackerMarkClient.onMarkAsPlayed(details: TrackDetails?) {
        onMarkAsPlayed(details ?: detailsOrThrow())
    }

    // ---- Persistence ------------------------------------------------------------------------------

    private suspend fun persist() {
        if (settings.getBoolean(KEY_KEEP_QUEUE) == false) return
        saving.withLock {
            val snapshot = mutex.withLock { queue.snapshot(currentPosition()) }
            runCatching {
                SealedFiles.write(queueFile, json.encodeToString(QueueSnapshot.serializer(), snapshot).encodeToByteArray(), cipher)
            }.onFailure { log.warn("Cannot save the queue", it) }
        }
    }

    /**
     * Fresh cover for a saved queue track, or null to keep its own. Local covers point at a
     * cache file that only resolves once the file is registered again in this run.
     */
    var restoredCover: ((extensionId: String, track: Track) -> dev.brahmkshatriya.echo.common.models.ImageHolder?)? = null

    private fun withCover(item: QueueItem): QueueItem {
        val cover = runCatching { restoredCover?.invoke(item.extensionId, item.track) }.getOrNull() ?: return item
        return item.copy(track = item.track.copy(cover = cover))
    }

    /**
     * Position to save for the current track. The engine only knows it once it plays that track: until
     * then (queue just restored, track still loading) it reports 0 or the position of the previous one.
     */
    private fun currentPosition(): Long {
        val current = queue.current ?: return 0
        val engineMs = engine.state.value.let { if (it.isIdle) 0 else it.positionMs }
        if (engineItem?.uid == current.uid && engineMs > 0) return engineMs
        return _state.value.let { if (it.current?.uid == current.uid) it.resumeMs else 0 }
    }

    /** Where to load [item] again after an error: where the engine stopped if it had it, else where it was to start. */
    private fun stoppedAt(item: QueueItem): Long =
        engine.state.value.positionMs.takeIf { engineItem?.uid == item.uid && it > 0 } ?: _state.value.resumeMs

    /** Restores the last queue (paused) if "keep queue" is enabled. */
    suspend fun restore() {
        if (settings.getBoolean(KEY_KEEP_QUEUE) == false) return
        val bytes = runCatching { SealedFiles.readOrNull(queueFile, cipher) }
            .onFailure { log.warn("Saved queue cannot be read, ignoring it", it) }.getOrNull() ?: return
        val saved = runCatching { json.decodeFromString(QueueSnapshot.serializer(), bytes.decodeToString()) }
            .getOrElse { log.warn("Saved queue is unreadable, ignoring it", it); return }
        val snapshot = saved.copy(items = saved.items.map(::withCover), original = saved.original?.map(::withCover))
        val missing = snapshot.items.filter { it.track.cover == null }
        log.info("Restored queue: {} tracks, {} local covers refreshed, {} without cover ({})", snapshot.items.size,
            snapshot.items.indices.count { snapshot.items[it].track.cover !== saved.items[it].track.cover }, missing.size,
            missing.groupingBy { it.extensionId }.eachCount())
        mutex.withLock {
            queue.restore(snapshot)
            Telemetry.event("queue.restored") { this["items"] = snapshot.items.size; this["position_ms"] = snapshot.positionMs }
            publish()
            _state.update { it.copy(resumeMs = snapshot.positionMs) }
        }
    }

    suspend fun saveNow() = persist()

    companion object {
        const val KEY_QUALITY = "stream_quality"
        const val KEY_UNMETERED_QUALITY = "unmetered_stream_quality"
        const val KEY_KEEP_QUEUE = "keep_queue"
        const val KEY_AUTO_RADIO = "auto_start_radio"
        const val KEY_PREFER_DOWNLOADS = "prefer_downloads"
        private const val RECENT_SONGS = 60
        private const val RESTART_THRESHOLD_MS = 3_000L

        /** No service sends music below this, in bits per second. */
        private const val LOWEST_BITRATE = 8_000L
        private const val MAX_CONSECUTIVE_ERRORS = 3
        private const val MAX_ADDRESSES = 4

        /** The song that starts has the network for itself at first. */
        private const val PREPARE_AFTER_MS = 1_500L

        /** Past that, the video is played. */
        private const val SONG_SEARCH_MS = 4_000L

        /** The addresses of streams expire, most after some hours. */
        private const val PREPARED_FOR_NS = 20 * 60_000_000_000L
        private const val REFUSED_AT_ONCE_NS = 3_000_000_000L
        private const val RETRY_PAUSE_MS = 500L

        /** An end more than this before the track's duration is a stream cut short. */
        private const val EARLY_END_MS = 10_000L
        private const val TICK_MS = 1_000L
        private const val MAX_TITLES = 50
        private val json = Json { ignoreUnknownKeys = true }
    }
}
