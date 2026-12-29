package dev.echodesktop.app.ui.player

import dev.echodesktop.app.platform.IS_DESKTOP
import dev.echodesktop.app.ui.components.CalmAnimations
import dev.echodesktop.app.ui.components.animateFloatCalmly
import dev.echodesktop.app.ui.components.shownCover
import dev.echodesktop.app.ui.selected
import dev.echodesktop.app.ui.components.cachedTextBlur
import dev.echodesktop.app.ui.components.RoundButton
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.core.telemetry.Telemetry
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.brahmkshatriya.echo.common.Extension
import dev.brahmkshatriya.echo.common.models.Lyrics
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.components.Cover
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.core.lyrics.FoundLyrics
import dev.echodesktop.core.lyrics.LrcFiles
import dev.echodesktop.core.lyrics.LyricBreaks
import dev.echodesktop.app.ui.m3.Look
import dev.echodesktop.core.lyrics.LyricsFetcher
import dev.echodesktop.app.WordServices
import dev.echodesktop.app.energy.EnergySaver
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.voice.HeardWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

/** Index of the line being sung at [positionMs], or -1. */
fun currentLine(lines: List<Lyrics.Item>, positionMs: Long): Int =
    lines.indexOfLast { it.startTime in 0..positionMs }

/** The queue item that plays; changes only with it. */
@Composable
internal fun currentSong(player: PlayerController) =
    remember(player) { player.state.map { it.current?.uid }.distinctUntilChanged() }.collectAsState(player.state.value.current?.uid)

/** How a lyric line looks at some distance from the one being sung. */
data class LineLook(val alpha: Float, val blurDp: Float, val scale: Float)

/** Lines of the full player: none is blurred, the next ones fade away and the sung ones step back. */
fun openLineLook(distance: Int?, focus: Boolean): LineLook = when {
    distance == null -> LineLook(0.85f, 0f, 1f)
    distance == 0 -> LineLook(1f, 0f, 1f)
    !focus -> LineLook(0.6f, 0f, 1f)
    distance < 0 -> LineLook(if (distance == -1) 0.34f else 0.2f, 0f, 1f)
    else -> LineLook((0.62f - 0.11f * (distance - 1)).coerceAtLeast(0.1f), 0f, 1f)
}

/** Where lyrics are shown: the side panel, the full-screen lyrics or, in the open, the full player. */
private enum class LyricsPlace { Panel, FullScreen, Open }

/** Look at [distance] lines from the sung one (null: plain or browsed lyrics), in the side panel and the full-screen lyrics. */
fun lineLook(distance: Int?, focus: Boolean): LineLook = when {
    distance == null -> LineLook(0.85f, 0f, 1f)
    distance == 0 -> LineLook(1f, 0f, 1f)
    else -> {
        val d = abs(distance)
        val alpha = (0.5f - 0.07f * (d - 1)).coerceAtLeast(0.22f)
        LineLook(if (focus) alpha else 0.6f, if (focus) minOf(d, 4) * 0.9f else 0f, 0.94f)
    }
}

/** The position is reported in 200 ms steps: light the next line a little early so it never lags the voice. */
internal const val LEAD_MS = 150L

/** How long lyrics wait for the player to know the duration of a track that comes without one. */
private const val DURATION_WAIT_MS = 4_000L

/** The song that plays is listened to first, and a song skipped at once costs nothing. */
private const val NEXT_SONG_AFTER_MS = 30_000L

/** Auto-scroll comes back this long after the user last scrolled by hand. */
private const val RESUME_AFTER_MS = 3500L

/**
 * Lyrics found during this session, so reopening the lyrics tab or the mini player never sends the
 * same requests again. "Nothing found" is not kept: it may only mean the network was down.
 */
private object LyricsMemory {
    private val map = object : LinkedHashMap<String, FoundLyrics>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FoundLyrics>?) = size > 64
    }

    /** Counts the lyrics chosen by hand, so that every open view shows them. */
    var choices by mutableIntStateOf(0)
        private set
    private val chosen = java.util.concurrent.ConcurrentHashMap<String, FoundLyrics>()

    fun choose(extensionId: String, trackId: String, found: FoundLyrics) {
        chosen["$extensionId\u0000$trackId"] = found
        choices++
    }

    /** Lyrics the user chose for this track: they win over saved and searched ones. */
    fun chosen(extensionId: String, trackId: String): FoundLyrics? = chosen["$extensionId\u0000$trackId"]

    private val searches = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    /** One search at a time per track: the lyrics tab and the mini player open together share its result. */
    suspend fun getOrSearch(extensionId: String, trackId: String, search: suspend () -> FoundLyrics?): FoundLyrics? {
        val key = "$extensionId\u0000$trackId"
        return searches.computeIfAbsent(key) { Mutex() }.withLock {
            get(extensionId, trackId) ?: search()?.also { put(extensionId, trackId, it) }
        }
    }

    private val improved: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The right lyrics, with the times of the words when they are known, looked for once per track. */
    suspend fun improve(extensionId: String, trackId: String, search: suspend () -> FoundLyrics?): FoundLyrics? {
        val key = "$extensionId\u0000$trackId"
        return searches.computeIfAbsent(key) { Mutex() }.withLock {
            if (key in improved) return get(extensionId, trackId)
            search()?.also { put(extensionId, trackId, it) }.also { improved += key }
        }
    }

    @Synchronized fun get(extensionId: String, trackId: String): FoundLyrics? = map["$extensionId\u0000$trackId"]
    @Synchronized fun put(extensionId: String, trackId: String, found: FoundLyrics) { map["$extensionId\u0000$trackId"] = found }
}

/** Lyrics of the current track as they load: [lines] stays null while [loading] or when none were found. */
class TrackLyrics(
    val lines: List<Lyrics.Item>?, val loading: Boolean, val source: String?,
    /** Times of the words of each line: those of the source, or likely ones ([WordTimes]). Material 3 look only. */
    val words: List<List<Lyrics.Item>>? = null,
)

/**
 * Finds the lyrics of the track being played: the .lrc saved with a download or next to a local
 * file first (works offline), then BetterLyrics and the other lyrics extensions, synced lyrics
 * winning over plain ones. Shared by the lyrics tab and the mini player.
 */
@Composable
fun rememberTrackLyrics(
    player: PlayerController,
    sources: List<Extension<*>>,
    localAudio: (extensionId: String, trackId: String) -> java.io.File?,
    /** Whether lyrics fetched for this local file may be saved next to it (true for downloads only). */
    keepLyricsFor: (java.io.File) -> Boolean = { false },
): TrackLyrics {
    val state by player.state.collectAsState()
    val item = state.current
    val track = state.loadedTrack ?: item?.track
    var lines by remember(track?.id) { mutableStateOf<List<Lyrics.Item>?>(null) }
    var loading by remember(track?.id) { mutableStateOf(true) }
    var source by remember(track?.id) { mutableStateOf<String?>(null) }
    var words by remember(track?.id) { mutableStateOf<List<List<Lyrics.Item>>?>(null) }
    LaunchedEffect(track?.id, sources.map { it.id }, LyricsMemory.choices) {
        loading = true
        lines = null
        if (track == null || item == null) { loading = false; return@LaunchedEffect }
        val start = System.nanoTime()
        // The queue item's id is the one downloads and playback match on (the loaded track may differ).
        val audio = withContext(Dispatchers.IO) { runCatching { localAudio(item.extensionId, item.track.id) }.getOrNull()?.takeIf { it.isFile } }
        val saved = audio?.let { withContext(Dispatchers.IO) { LrcFiles.load(it, tr("this computer")) } }
        // The search is matched on the duration: without one in the track, wait a moment for the player's.
        val duration = track.duration?.takeIf { it > 0 } ?: withTimeoutOrNull(DURATION_WAIT_MS) {
            player.state.first { !it.isLoading || it.error != null }
            player.engineState.first { (it.durationMs ?: 0) > 0 }.durationMs
        }
        val chosen = LyricsMemory.chosen(item.extensionId, item.track.id)
        val video = state.isVideoClip
        val found = when {
            chosen != null -> chosen
            saved != null -> saved.checked(duration)
            else -> LyricsMemory.getOrSearch(item.extensionId, item.track.id) {
                LyricsFetcher.fetch(LyricsFetcher.preferred(sources), item.extensionId, track, wantTimed = true, durationMs = duration)
            }?.takeIf { it.isReliable(video) }?.also { fetched ->
                // A downloaded file without saved lyrics keeps them from now on: no more requests for it.
                if (audio != null && keepLyricsFor(audio)) {
                    withContext(Dispatchers.IO) { runCatching { LrcFiles.write(audio, fetched.lines, fetched.words) } }
                }
            }
        }
        words = found?.words
        lines = found?.lines
        source = found?.source
        Telemetry.event("lyrics.result") {
            track(item.extensionId, track)
            this["found"] = found != null
            this["from"] = found?.source
            this["video"] = video
            this["track_ms"] = duration
            this["last_line_ms"] = found?.lines?.maxOfOrNull { it.startTime }
            this["synced"] = found?.lines?.any { it.startTime > 0 }
            this["lines"] = found?.lines?.size
            durationMs = (System.nanoTime() - start) / 1_000_000
        }
        loading = false
        if (found == null) return@LaunchedEffect
        suspend fun hear(lyrics: FoundLyrics) {
            // The Light look has no use for the times of the words, only for those of the lines.
            if (lyrics.words != null || (lyrics.timed && !Look.material3)) return
            val heard = WordServices.heard ?: return
            // About ten seconds of work, once for each song: not on a computer that saves its energy.
            val saving = EnergySaver.active
            val file = audio?.let { HeardWords.Song.of(it) }
            fun show(placed: FoundLyrics) {
                words = placed.words
                lines = placed.lines
            }
            if (file != null) return heard.follow(file, lyrics, duration, onlyKept = saving).collect { show(it) }
            // Another address comes when the first one is refused: it is the one to listen to.
            player.state.mapNotNull { now -> now.soundSource.takeIf { now.current?.uid == item.uid } }.distinctUntilChanged().collectLatest { stream ->
                val placed = if ("://" !in stream) heard.follow(HeardWords.Song.of(java.io.File(stream)), lyrics, duration, onlyKept = saving)
                else WordServices.hearStream(HeardWords.Song("${item.extensionId}\n${track.id}\n$duration", stream, track.title), stream, lyrics, duration, onlyKept = saving)
                placed.collect { show(it) }
            }
        }
        // The lines are on screen: the right ones when they are for another song, and the times of the words, may follow
        // from someone else. Never for lyrics that are on this computer or that were chosen by hand.
        val better = if (saved != null || chosen != null) null else LyricsMemory.improve(item.extensionId, item.track.id) {
            LyricsFetcher.improve(found, LyricsFetcher.preferred(sources), WordServices.all, item.extensionId, track, duration, withWords = Look.material3)
        }
        if (better?.isReliable(video) == false) {
            // Those on screen are for another song, and the right ones have no times.
            words = null
            lines = null
            source = null
            return@LaunchedEffect
        }
        if (better != null && better != found) {
            if (audio != null && keepLyricsFor(audio)) withContext(Dispatchers.IO) { runCatching { LrcFiles.write(audio, better.lines, better.words) } }
            words = better.words
            lines = better.lines
            source = better.source
        }
        hear(better ?: found)
    }
    // The next song is listened to in advance, so that its words are right from the first one.
    val next = state.items.getOrNull(state.index + 1)
    LaunchedEffect(track?.id, next?.uid) {
        val heard = WordServices.heard ?: return@LaunchedEffect
        if (next == null) return@LaunchedEffect
        delay(NEXT_SONG_AFTER_MS)
        if (EnergySaver.active) return@LaunchedEffect
        val file = withContext(Dispatchers.IO) { runCatching { localAudio(next.extensionId, next.track.id) }.getOrNull()?.takeIf { it.isFile } } ?: return@LaunchedEffect
        val text = withContext(Dispatchers.IO) { LrcFiles.load(file, "") }?.checked(next.track.duration) ?: return@LaunchedEffect
        if (text.words == null && (Look.material3 || !text.timed)) heard.follow(HeardWords.Song.of(file), text, next.track.duration).collect()
    }
    val length = track?.duration?.takeIf { it > 0 } ?: player.engineState.value.durationMs
    val song = remember(lines, words, length) { lines?.let { LyricBreaks.mark(it, words, length) } }
    // On a computer the words are soon placed by listening to the song. A phone does not listen: likely times would often
    // light a word before it is sung, so the whole line lights up when no source knows its words.
    return TrackLyrics(song?.lines, loading, source, song?.words.takeIf { Look.material3 && (IS_DESKTOP || words != null) })
}

@Composable
fun LyricsView(
    player: PlayerController,
    sources: List<Extension<*>>,
    /** Audio file on this computer for a track (downloaded or local), whose saved .lrc lyrics work offline. */
    localAudio: (extensionId: String, trackId: String) -> java.io.File? = { _, _ -> null },
    keepLyricsFor: (java.io.File) -> Boolean = { false },
    /** Given by the full player, which shows the lyrics on its own background and opens the search itself. */
    openPicker: MutableState<Boolean>? = null,
) {
    val state by player.state.collectAsState()
    val track = state.loadedTrack ?: state.current?.track
    val found = rememberTrackLyrics(player, sources, localAudio, keepLyricsFor)
    androidx.compose.runtime.DisposableEffect(Unit) {
        Telemetry.feature("lyrics", true)
        onDispose { Telemetry.feature("lyrics", false) }
    }
    val lines = found.lines
    val loading = found.loading
    val source = found.source
    var fullScreen by remember { mutableStateOf(false) }
    val ownPicker = remember(track?.id) { mutableStateOf(false) }
    var picking by openPicker ?: ownPicker
    val playing = state.current
    if (picking && track != null && playing != null) {
        LyricsPicker(
            sources, playing.extensionId, track, track.duration ?: player.engineState.value.durationMs,
            onChosen = { found ->
                // A downloaded file keeps the chosen lyrics, in place of the wrong ones.
                withContext(Dispatchers.IO) {
                    runCatching {
                        localAudio(playing.extensionId, playing.track.id)?.takeIf { it.isFile && keepLyricsFor(it) }?.let { LrcFiles.write(it, found.lines, found.words) }
                    }
                }
                LyricsMemory.choose(playing.extensionId, playing.track.id, found)
            },
            onClose = { picking = false },
        )
    }
    if (openPicker != null) {
        OpenLyrics(player, lines, found.words, loading, source, noteMissing = sources.none { it.isEnabled && LyricsFetcher.isBetterLyrics(it) })
        return
    }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    sourceLabel(source, lines),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (track != null && !loading) {
                    RoundButton(LineIcons.Search, tr("Choose other lyrics"), iconSize = 18.dp) { picking = true }
                }
                if (lines != null) {
                    RoundButton(LineIcons.Expand, tr("Full-screen lyrics"), iconSize = 18.dp) { fullScreen = true }
                }
            }
            if (sources.none { it.isEnabled && LyricsFetcher.isBetterLyrics(it) }) BetterLyricsNote(Modifier.padding(horizontal = 12.dp))
            when {
                loading -> dev.echodesktop.app.ui.components.Spinner(Modifier.padding(24.dp), tag = "lyrics")
                lines == null -> Text(tr("No lyrics found"), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> SyncedLyrics(player, lines, found.words, LyricsPlace.Panel, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }

    val shown = lines
    if (fullScreen && shown != null && track != null) {
        Popup(onDismissRequest = { fullScreen = false }, properties = PopupProperties(focusable = true)) { OverCover {
            Box(
                Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { fullScreen = false; true } else false
                },
            ) {
                PlayerBackdrop(track.shownCover(), dynamicColors = true)
                BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
                    val coverSize = (maxHeight * 0.42f).coerceIn(140.dp, 380.dp)
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(56.dp)) {
                        Column(
                            Modifier.weight(0.4f).fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Cover(track.shownCover(), coverSize)
                            Spacer(Modifier.height(20.dp))
                            Text(track.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(track.artists.joinToString(", ") { it.name }, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(12.dp))
                            Box(Modifier.widthIn(max = coverSize + 80.dp)) { PlayerControls(player) }
                        }
                        SyncedLyrics(player, shown, found.words, LyricsPlace.FullScreen, Modifier.weight(0.6f).fillMaxSize())
                    }
                }
                RoundButton(LineIcons.Close, tr("Exit full screen (Esc)"), Modifier.align(Alignment.TopEnd).padding(12.dp), size = 40.dp) { fullScreen = false }
            }
        } }
    }
}

private fun sourceLabel(source: String?, lines: List<Lyrics.Item>?): String = source?.let {
    tr(if (lines?.any { l -> l.startTime >= 0 } == false) "Lyrics from {} (not synced)" else "Lyrics from {}", it)
}.orEmpty()

/** Lyrics of the full player: straight on its background, with their source underneath. */
@Composable
private fun OpenLyrics(player: PlayerController, lines: List<Lyrics.Item>?, words: List<List<Lyrics.Item>>?, loading: Boolean, source: String?, noteMissing: Boolean) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> dev.echodesktop.app.ui.components.Spinner(Modifier.align(Alignment.Center), tag = "lyrics", color = MaterialTheme.colorScheme.onSurface)
                lines == null -> Text(tr("No lyrics found"), Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> SyncedLyrics(player, lines, words, LyricsPlace.Open, Modifier.fillMaxSize())
            }
        }
        if (noteMissing) BetterLyricsNote(Modifier.padding(start = 8.dp))
        else if (source != null) {
            Text(
                sourceLabel(source, lines), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Small reminder shown in the lyrics tab while BetterLyrics is missing: timed lyrics come from the BetterLyrics extension. */
@Composable
private fun BetterLyricsNote(modifier: Modifier = Modifier) {
    Row(modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(LineIcons.Alert, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(13.dp))
        Spacer(Modifier.size(6.dp))
        Text(
            tr("Note: install the BetterLyrics extension for synced lyrics to work properly."),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Lyrics that follow the song: the sung line stays centred, bright and sharp; the others fade and blur with distance.
 * Nothing animates between line changes, and the view only recomposes when the sung line changes.
 */
@Composable
private fun SyncedLyrics(player: PlayerController, lines: List<Lyrics.Item>, words: List<List<Lyrics.Item>>?, place: LyricsPlace, modifier: Modifier) {
    // The full player keeps the sung line in the upper part, so that more of the next ones show.
    val anchor = if (place == LyricsPlace.Open) OPEN_ANCHOR else 0.5f
    val timed = remember(lines) { lines.any { it.startTime >= 0 } }
    // The times get better while the song is listened to: the same lyrics, which stay where they are.
    val song by currentSong(player)
    var current by remember(song) { mutableIntStateOf(-1) }
    LaunchedEffect(lines, timed) {
        if (!timed) return@LaunchedEffect
        player.engineState.map { currentLine(lines, it.positionMs + LEAD_MS) }.distinctUntilChanged().collect { current = it }
    }
    val clock = remember(player) { LyricClock(player) }
    val listState = rememberLazyListState()
    var follow by remember(song) { mutableStateOf(true) }
    var userScrolls by remember { mutableIntStateOf(0) }
    // Programmatic scrolls do not go through nested scrolling: anything seen here comes from the wheel or trackpad.
    val userScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { userScrolls++; return Offset.Zero }
            override suspend fun onPreFling(available: Velocity): Velocity { userScrolls++; return Velocity.Zero }
        }
    }
    LaunchedEffect(userScrolls) {
        if (userScrolls == 0 || !timed) return@LaunchedEffect
        follow = false
        delay(RESUME_AFTER_MS)
        follow = true
    }
    var firstPlacement by remember(song) { mutableStateOf(true) }
    LaunchedEffect(current, follow) {
        if (!follow || current < 0) return@LaunchedEffect
        listState.centerOn(current, animate = !firstPlacement, anchor = anchor)
        firstPlacement = false
    }

    val fade = remember { if (dev.echodesktop.app.ui.components.PerfFlags.lyricsFade) EdgeFade() else null }
    BoxWithConstraints(modifier) {
        val above = maxHeight * anchor
        val below = maxHeight - above
        val openSize = (maxWidth.value * 0.058f).coerceIn(24f, 44f)
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = if (timed) above else 8.dp, bottom = if (timed) below else 24.dp),
            modifier = Modifier.fillMaxSize().nestedScroll(userScroll)
                .then(if (fade != null) Modifier.onGloballyPositioned { fade.listTop = it.positionInWindow().y; fade.listHeight = it.size.height.toFloat() } else Modifier),
        ) {
            itemsIndexed(lines) { i, line ->
                if (LyricBreaks.isBreak(line)) {
                    val size = when (place) { LyricsPlace.Panel -> 20f; LyricsPlace.FullScreen -> 34f; LyricsPlace.Open -> openSize }
                    val ink = MaterialTheme.colorScheme.onSurface
                    val light = lyricLight()
                    return@itemsIndexed LyricBreakLine(
                        line, if (current >= 0) i - current else null, clock, size, start = if (Look.material3 || place == LyricsPlace.Panel) 12.dp else 8.dp,
                        waiting = if (Look.material3) light.waiting else ink.copy(alpha = 0.35f), lit = if (Look.material3) light.sung else ink,
                        Modifier.edgeFade(fade), onClick = { player.seekTo(line.startTime); follow = true },
                    )
                }
                if (Look.material3) {
                    val size = when (place) { LyricsPlace.Panel -> 17f; LyricsPlace.FullScreen -> 28f; LyricsPlace.Open -> openSize * 0.72f }
                    return@itemsIndexed ExpressiveLyricLine(
                        line.text, words?.getOrNull(i).orEmpty(), clock, if (timed && current >= 0) i - current else null, focus = follow, timed, size,
                        Modifier.edgeFade(fade), if (line.startTime >= 0) ({ player.seekTo(line.startTime); follow = true }) else null,
                    )
                }
                LyricLine(
                    line.text,
                    fade = fade,
                    distance = if (timed && current >= 0) i - current else null,
                    focus = follow,
                    place = place,
                    openSize = openSize,
                    onClick = if (line.startTime >= 0) ({ player.seekTo(line.startTime); follow = true }) else null,
                )
            }
        }
        if (timed) {
            AnimatedVisibility(!follow, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), enter = fadeIn(), exit = fadeOut()) {
                Text(
                    tr("Back to the current line"),
                    Modifier.clip(Corners.Pill).background(MaterialTheme.colorScheme.selected)
                        .clickable { follow = true }.padding(horizontal = 14.dp, vertical = 7.dp),
                    color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun LyricLine(text: String, fade: EdgeFade?, distance: Int?, focus: Boolean, place: LyricsPlace, openSize: Float, onClick: (() -> Unit)?) {
    val large = place != LyricsPlace.Panel
    val look = if (place == LyricsPlace.Open) openLineLook(distance, focus) else lineLook(distance, focus)
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val spec = tween<Float>(450, easing = FastOutSlowInEasing)
    val alpha by animateFloatCalmly(if (hovered && onClick != null) maxOf(look.alpha, 0.9f) else look.alpha, spec)
    val blur by animateFloatCalmly(if (hovered) 0f else look.blurDp * (if (large) 1.4f else 1f), spec)
    val scale by animateFloatCalmly(look.scale, spec)
    val density = LocalDensity.current
    val ink = MaterialTheme.colorScheme.onSurface
    // The fade is applied by the drawing itself (text colour, or the alpha of the blurred
    // bitmap), not by a layer alpha: a layer alpha renders every line offscreen on every frame
    // of the window, which made the open lyrics panel cost ~15 points of a core.
    val sharp = { with(density) { blur.dp.toPx() } < 0.5f }
    BasicText(
        text.ifBlank { "♪" },
        modifier = Modifier.fillMaxWidth().edgeFade(fade)
            .then(if (onClick != null) Modifier.clickable(interactionSource = hover, indication = null, onClick = onClick) else Modifier)
            .padding(horizontal = if (large) 8.dp else 12.dp, vertical = if (large) 12.dp else 8.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .cachedTextBlur(blur.dp, text, ink, alpha = { alpha }),
        style = LocalTextStyle.current.merge(
            fontSize = when (place) { LyricsPlace.Panel -> 20.sp; LyricsPlace.FullScreen -> 34.sp; LyricsPlace.Open -> openSize.sp },
            lineHeight = when (place) { LyricsPlace.Panel -> 26.sp; LyricsPlace.FullScreen -> 42.sp; LyricsPlace.Open -> (openSize * 1.22f).sp },
            fontWeight = FontWeight.Bold,
        ),
        color = { ink.copy(alpha = if (sharp()) alpha else 1f) },
    )
}

/** Where the lyrics list sits in the window, for [edgeFade]. */
private class EdgeFade {
    var listTop by mutableFloatStateOf(0f)
    var listHeight by mutableFloatStateOf(0f)
}

/** Height of the sung line in the full player, from the top of the lyrics. */
private const val OPEN_ANCHOR = 0.34f

/** Share of the list height, at the top and at the bottom, over which lines fade out. */
private const val FADE_EDGE = 0.12f

/**
 * Fades the top and bottom of the lyrics instead of cutting them: the same vertical gradient
 * mask over the list as before, but applied line by line and only to the lines crossing the
 * faded bands. Masking the whole list in an offscreen layer cost ~18 points of a core while
 * playing (re-rendered on every window frame); now only one or two small lines are.
 */
@Composable
private fun Modifier.edgeFade(fade: EdgeFade?): Modifier {
    if (fade == null) return this
    var top by remember { mutableFloatStateOf(0f) }
    fun crosses(height: Float): Boolean {
        val h = fade.listHeight
        return h > 0f && (top < h * FADE_EDGE || top + height > h * (1 - FADE_EDGE))
    }
    return onGloballyPositioned { top = it.positionInWindow().y - fade.listTop }
        .graphicsLayer { compositingStrategy = if (crosses(size.height)) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            drawContent()
            if (crosses(size.height)) {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent, FADE_EDGE to Color.Black, 1 - FADE_EDGE to Color.Black, 1f to Color.Transparent,
                        startY = -top, endY = fade.listHeight - top,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
}

/** Scrolls so that item [index] is centred at [anchor] of the viewport height (0.5: in the middle). */
internal suspend fun LazyListState.centerOn(index: Int, animate: Boolean, durationMs: Int = 700, anchor: Float = 0.5f) {
    fun target() = layoutInfo.viewportStartOffset + (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset) * anchor
    var info = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (info == null) {
        scrollToItem(index)
        info = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
        val center = target()
        scrollBy(info.offset + info.size / 2f - center)
        return
    }
    val center = target()
    val delta = info.offset + info.size / 2f - center
    if (animate) CalmAnimations.run { animateScrollBy(delta, tween(durationMs, easing = FastOutSlowInEasing)) } else scrollBy(delta)
}
