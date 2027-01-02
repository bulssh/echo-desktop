package dev.echodesktop.core.playback

import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import kotlin.math.pow

/** Why a station is lowered: it announces an advert, adverts are heard, the listener says so, or it has announced no song for a while. */
enum class AdBreak { Announced, Heard, Pointed, NoSong }

/** What is heard during the adverts. */
enum class AdAnswer(val key: String) {
    /** The station, at a tenth of its sound. */
    Lower("lower"),
    /** A song played lately. */
    Music("music"),
    /** Another favourite station. */
    Station("station");

    companion object { fun from(key: String?) = entries.firstOrNull { it.key == key } ?: Lower }
}

/** Something to hear in place of the adverts: what it is, how to open it. */
class AdFilling(val item: QueueItem, val open: suspend () -> EngineSource?)

/**
 * Lowers the sound of a station during its adverts, and can play something else meanwhile. The station stays connected
 * all along, so that it is back at once. Called by one coroutine or under the lock of the player.
 */
class AdBreaks(
    private val engine: AudioEngine, private val settings: KeyValueStore, private val scope: CoroutineScope,
    /** A second player, made for the time of a break; null when there is none. */
    private val second: (() -> AudioEngine?)?,
    private val fillings: suspend (AdAnswer) -> List<AdFilling>,
    private val noSongMs: Long = NO_SONG_MS,
    /** For the stations that announce nothing. */
    private val ear: AdvertEar? = null,
    private val onChange: (AdBreak?) -> Unit,
) {
    private val log = LoggerFactory.getLogger(AdBreaks::class.java)
    private var now: AdBreak? = null
    private var songAtStart: String? = null
    /** The listener wants to hear these adverts. */
    private var letThrough: AdBreak? = null
    /** Songs announced since the start, and how many times each: what comes back again and again is a slogan. */
    private val songs = HashMap<String, Int>()
    private var waiting: Job? = null
    private var timer: Job? = null
    /** What is left of the break, and whether the station said how long it is. */
    @Volatile private var leftMs = 0L
    private var timed = false
    private var listening: Job? = null
    private var hearsAdverts = false
    private var fade: Job? = null
    private var filler: Job? = null
    private var gain = 1.0
    /** The song that filled the last break goes on where it was. */
    private var left: Pair<QueueItem, Long>? = null

    val enabled get() = settings.getBoolean(KEY_ANNOUNCED) ?: true

    /** Listens to the station that starts, when that is wanted. */
    @Synchronized
    fun listen(source: EngineSource) {
        listening?.cancel()
        val ear = ear?.takeIf { settings.getBoolean(KEY_HEARD) ?: true } ?: return
        listening = scope.launch {
            // The connection may end, and the player open another one: as long as this station plays, it is listened to.
            var again = AGAIN_MS
            while (true) {
                val began = System.nanoTime()
                ear.listen(source).buffer(Channel.UNLIMITED).collect { change ->
                    // The sound is known before it is heard.
                    while (engine.state.value.positionMs < change.atMs) delay(HEARD_TICK_MS)
                    onHeard(change.areAdverts)
                }
                // Nothing is known of what follows.
                onHeard(false)
                again = if (System.nanoTime() - began > AGAIN_MOST_MS * 1_000_000) AGAIN_MS else minOf(again * 2, AGAIN_MOST_MS)
                delay(again)
            }
        }
    }

    @Synchronized
    private fun onHeard(adverts: Boolean) {
        hearsAdverts = adverts
        if (adverts) {
            if (now == null && letThrough == null) begin(AdBreak.Heard, LONGEST_MS)
        } else {
            if (letThrough == AdBreak.Heard) letThrough = null
            if (now == AdBreak.Heard || now == AdBreak.Pointed) end("no more adverts are heard")
        }
    }

    /** Each text of the station: an advert, a song, or neither. */
    @Synchronized
    fun onTitle(sign: AdSign?, song: OnAirSong?) {
        if (sign != null) {
            if (enabled && letThrough == null && (now == null || now == AdBreak.Announced)) begin(AdBreak.Announced, sign.lengthMs?.plus(GRACE_MS) ?: AdSign.MAX_MS, sign.lengthMs != null)
            return
        }
        val isSong = song?.artist != null && songs.merge(song.text, 1, Int::plus)!! < SLOGAN
        if (isSong || letThrough == AdBreak.Announced) letThrough = null
        when (now) {
            AdBreak.Announced -> (leftMs - GRACE_MS).let { rest ->
                // The next text often comes a little before its sound: the announced length is the one to trust.
                if (timed && rest in -GRACE_MS..EARLY_MS) { leftMs = rest.coerceAtLeast(0) + MARGIN_MS; timed = false } else if (timed || leftMs > EARLY_MS) end("the station goes on")
            }
            // A title often comes before its song, or much later: the sound is the one to trust.
            AdBreak.Heard -> Unit
            AdBreak.Pointed -> if (isSong && song.text != songAtStart) end("a song is announced")
            AdBreak.NoSong -> if (isSong) end("a song is announced")
            null -> Unit
        }
        if (now == null) songAtStart = song?.text
        if (isSong) waiting?.cancel() else waitForSong()
    }

    /** On the stations that name their songs, what is between two of them: adverts, news, hosts. */
    private fun waitForSong() {
        val namesSongs = songs.values.count { it < SLOGAN } >= 2
        if (settings.getBoolean(KEY_SONGS_ONLY) != true || !namesSongs || waiting?.isActive == true) return
        waiting = scope.launch {
            var ms = 0L
            while (ms < noSongMs) { delay(TICK_MS); if (isHeard()) ms += TICK_MS }
            synchronized(this@AdBreaks) { if (waiting == coroutineContext[Job] && now == null && letThrough == null) begin(AdBreak.NoSong, LONGEST_MS) }
        }
    }

    /** Neither paused nor still connecting: an opening advert is announced before its first sound. */
    private fun isHeard() = engine.state.value.let { !it.isPaused && !it.isBuffering && !it.isIdle }

    /** The button: lowers what is heard now, or brings the sound back. */
    @Synchronized
    fun toggle() {
        val before = now
        if (before != null) {
            letThrough = before.takeIf { it != AdBreak.Pointed }
            end("asked by the listener")
        } else {
            letThrough = null
            begin(AdBreak.Pointed, POINTED_MS)
        }
    }

    /** Another station, or nothing any more: its full sound at once. */
    @Synchronized
    fun reset() {
        letThrough = null
        listening?.cancel()
        hearsAdverts = false
        songAtStart = null
        songs.clear()
        waiting?.cancel()
        stop()
        fade?.cancel()
        if (gain != 1.0) { gain = 1.0; engine.setGain(1.0) }
    }

    private fun begin(by: AdBreak, lengthMs: Long, timed: Boolean = false) {
        timer?.cancel()
        leftMs = lengthMs
        this.timed = timed
        timer = scope.launch {
            // Only the time that is listened to counts.
            while (leftMs > 0) { delay(TICK_MS); if (isHeard()) leftMs -= TICK_MS }
            synchronized(this@AdBreaks) { if (timer == coroutineContext[Job]) end("its time has passed") }
        }
        if (now != null) return
        now = by
        log.info("Adverts ({}): the sound goes down", by)
        onChange(by)
        // An advert that comes before anything else, on connecting: not even its first moment is loud.
        if (engine.state.value.positionMs < AT_START_MS) { fade?.cancel(); gain = LOW; engine.setGain(LOW) } else fadeTo(LOW)
        val answer = AdAnswer.from(settings.getString(KEY_ANSWER))
        if (answer != AdAnswer.Lower && second != null) filler = scope.launch { fill(answer) }
    }

    private fun end(why: String) {
        // The adverts that follow the one that was announced.
        if (now == AdBreak.Announced && hearsAdverts && letThrough == null) {
            now = AdBreak.Heard
            timer?.cancel()
            return begin(AdBreak.Heard, LONGEST_MS)
        }
        log.info("End of the adverts: {}", why)
        stop()
        fadeTo(1.0)
    }

    private fun stop() {
        timer?.cancel()
        filler?.cancel()
        filler = null
        if (now == null) return
        now = null
        onChange(null)
    }

    private fun fadeTo(wanted: Double) {
        fade?.cancel()
        fade = scope.launch { glide(gain, wanted, if (wanted < gain) DOWN_MS else UP_MS) { synchronized(this@AdBreaks) { gain = it; engine.setGain(it) } } }
    }

    /** Even steps in decibels: that is how the ear hears a sound go down. */
    private suspend fun glide(from: Double, to: Double, ms: Long, set: (Double) -> Unit) {
        val start = from.coerceAtLeast(SILENT)
        val ratio = to.coerceAtLeast(SILENT) / start
        val steps = (ms / STEP_MS).toInt()
        for (i in 1 until steps) { set(start * ratio.pow(i.toDouble() / steps)); delay(STEP_MS) }
        set(to)
    }

    private suspend fun fill(answer: AdAnswer) {
        val engine2 = try { second?.invoke() } catch (e: Exception) { log.warn("No second player", e); null } ?: return
        var playing: QueueItem? = null
        try {
            val choice = fillings(answer).let { all -> left?.takeIf { answer == AdAnswer.Music }?.let { (item, _) -> all.sortedBy { it.item.track.id != item.track.id } } ?: all }
            for (one in choice.take(TRIES)) {
                val source = try { one.open() } catch (e: CancellationException) { throw e } catch (e: Exception) { log.debug("Cannot play this instead: {}", e.toString()); null } ?: continue
                val at = left?.takeIf { it.first.track.id == one.item.track.id }?.second ?: 0
                engine2.setGain(0.0)
                engine2.load(source, at, true)
                val heard = withTimeoutOrNull(START_MS) {
                    merge(engine2.events.map { it is EngineEvent.Loaded }, engine2.state.filter { it.positionMs > at && !it.isBuffering && !it.isIdle }.map { true }).first()
                } == true
                if (!heard || engine2.streamTitle.value?.let { AdSign.of(it.text) } != null) continue
                playing = one.item.takeIf { answer == AdAnswer.Music }
                log.info("Something else is played during the adverts")
                fadeTo(0.0)
                glide(0.0, 1.0, UP_MS, engine2::setGain)
                engine.state.collect { if (it.isPaused) engine2.pause() else engine2.play() }
            }
        } finally {
            playing?.let { left = it to engine2.state.value.positionMs }
            // The caller does not wait for the last second of the song.
            scope.launch { if (playing != null || !engine2.state.value.isIdle) glide(1.0, 0.0, OUT_MS, engine2::setGain) }.invokeOnCompletion { engine2.close() }
        }
    }

    companion object {
        const val KEY_ANNOUNCED = "radio_ads_announced"
        const val KEY_HEARD = "radio_ads_heard"
        /** Off by default: it lowers the hosts and the news too. */
        const val KEY_SONGS_ONLY = "radio_songs_only"
        const val KEY_BUTTON = "radio_ads_button"
        const val KEY_ANSWER = "radio_ads_answer"

        /** A tenth of the sound: still heard, far behind. */
        const val LOW = 0.1
        private const val SILENT = 0.003
        private const val STEP_MS = 30L
        private const val DOWN_MS = 300L
        private const val UP_MS = 1_200L
        private const val OUT_MS = 900L
        private const val AT_START_MS = 1_500L
        private const val TICK_MS = 200L
        private const val HEARD_TICK_MS = 100L
        /** Before listening again to a station whose sound ended, longer and longer when it cannot be read. */
        private const val AGAIN_MS = 1_000L
        private const val AGAIN_MOST_MS = 60_000L

        /** Between the announced end of an advert and the text that comes next. */
        private const val GRACE_MS = 1_500L

        /** Most breaks are shorter; the button, or the next song, ends it before. */
        private const val POINTED_MS = 4 * 60_000L
        private const val EARLY_MS = 5_000L
        /** Better a moment of music too low than the last word of an advert too loud. */
        private const val MARGIN_MS = 400L
        private const val SLOGAN = 3

        /** Jingles and announcements are shorter. */
        private const val NO_SONG_MS = 20_000L
        private const val LONGEST_MS = 12 * 60_000L
        private const val START_MS = 8_000L
        private const val TRIES = 4
    }
}
