package dev.echodesktop.core.playback.mix

import dev.brahmkshatriya.echo.common.MusicExtension
import dev.brahmkshatriya.echo.common.clients.ArtistClient
import dev.brahmkshatriya.echo.common.clients.RadioClient
import dev.brahmkshatriya.echo.common.clients.TrackClient
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.Feed
import dev.brahmkshatriya.echo.common.models.Feed.Companion.pagedDataOfFirst
import dev.brahmkshatriya.echo.common.models.Shelf
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.extensions.ExtensionCalls.getIf
import dev.echodesktop.core.playback.HistoryEntry
import dev.echodesktop.core.playback.QueueItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory

/** Extra candidates for a mix, e.g. files of the local library. [query] says what the mix is about. */
fun interface MixCandidateProvider {
    suspend fun candidates(query: MixQuery): List<MixCandidate>
}

/** What a provider gets: the track to expand and the artists and genre tokens linked to the mix. */
data class MixQuery(val seed: MixCandidate, val artists: Set<String>, val genres: Set<String>, val limit: Int)

/**
 * Runs a TrackMix: gathers candidates from the seed's extension (radio, related shelves, artist
 * and similar artists), from extra providers (local library) and from the listening history,
 * then lets [TrackMixSession] choose. Sources fail independently: a mix starts as soon as one
 * of them answers.
 */
class TrackMixer(
    private val musicExtensions: () -> List<MusicExtension>,
    private val history: () -> List<HistoryEntry>,
    private val config: () -> TrackMixConfig = { TrackMixConfig() },
) {
    private val log = LoggerFactory.getLogger(TrackMixer::class.java)

    /** Providers added by the application (local library). */
    @Volatile var providers: List<MixCandidateProvider> = emptyList()

    @Volatile private var session: TrackMixSession? = null
    private val mixUids = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val byUid = java.util.concurrent.ConcurrentHashMap<String, MixCandidate>()

    val isActive: Boolean get() = session != null

    fun isMixItem(uid: String) = uid in mixUids

    /** Starts a new mix from [seed] and returns its first [size] tracks (empty when nothing was found). */
    suspend fun start(seed: QueueItem, size: Int = BATCH): List<QueueItem> {
        stop()
        val seedCandidate = MixCandidate(seed.extensionId, seed.track, MixSource.Radio)
        val plays = history()
        val trackPlays = plays.groupingBy { it.item.track.let(TrackFeatures::of).key }.eachCount()
        val artistPlays = plays.flatMap { TrackFeatures.of(it.item.track).artists }.groupingBy { it }.eachCount()
        val s = TrackMixSession(seedCandidate, config(), trackPlays, artistPlays)
        expand(s, seedCandidate)
        s.addCandidates(historyCandidates(plays, s))
        session = s
        log.info("TrackMix started from '{}' with {} candidates", seed.track.title, s.available)
        return take(s, size)
    }

    /** More tracks for the running mix, fetching new candidates when the pool runs low. */
    suspend fun refill(size: Int = BATCH): List<QueueItem> {
        val s = session ?: return emptyList()
        if (s.available < size * 2) {
            val from = synchronized(s) { s.nextExpansionSeed() }
            expand(s, from)
        }
        if (session !== s) return emptyList()
        return take(s, size)
    }

    fun stop() {
        session = null
        mixUids.clear()
        byUid.clear()
    }

    fun onSkipped(item: QueueItem) {
        val s = session ?: return
        val c = byUid[item.uid] ?: return
        synchronized(s) { s.onSkipped(c) }
    }

    fun onCompleted(item: QueueItem) {
        val s = session ?: return
        val c = byUid[item.uid] ?: return
        synchronized(s) { s.onCompleted(c) }
    }

    private fun take(s: TrackMixSession, size: Int): List<QueueItem> = synchronized(s) {
        s.nextBatch(size).map { c ->
            QueueItem(c.extensionId, c.track).also { mixUids += it.uid; byUid[it.uid] = c }
        }
    }

    private suspend fun expand(s: TrackMixSession, from: MixCandidate) {
        val found = extensionCandidates(from)
        synchronized(s) { s.addCandidates(found) }
        val query = synchronized(s) { MixQuery(from, s.relatedArtists, s.relatedGenres, LOCAL_LIMIT) }
        for (provider in providers) {
            val extra = runCatching { withTimeoutOrNull(SOURCE_TIMEOUT_MS) { provider.candidates(query) } }
                .onFailure { log.warn("TrackMix provider failed", it) }.getOrNull().orEmpty()
            synchronized(s) { s.addCandidates(extra) }
        }
    }

    private suspend fun extensionCandidates(from: MixCandidate): List<MixCandidate> = coroutineScope {
        val ext = musicExtensions().find { it.id == from.extensionId && it.isEnabled } ?: return@coroutineScope emptyList()
        val id = ext.id
        val track = from.track
        val radio = async {
            source("radio", id) {
                ext.getIf<RadioClient, List<Track>> {
                    val r = loadRadio(radio(track, null))
                    loadTracks(r).firstPage()
                }.getOrThrow().orEmpty().take(PER_SOURCE)
            }.mapIndexed { i, t -> MixCandidate(id, t, MixSource.Radio, i) }
        }
        val related = async {
            source("related", id) {
                ext.getIf<TrackClient, Feed<Shelf>?> { loadFeed(track) }.getOrThrow()?.firstPage().orEmpty()
            }
        }
        val mainArtist = track.artists.firstOrNull()
        val artist = async {
            if (mainArtist == null) emptyList() else source("artist", id) {
                ext.getIf<ArtistClient, List<Shelf>> { loadFeed(loadArtist(mainArtist)).firstPage() }.getOrThrow().orEmpty()
            }
        }
        val relatedShelves = related.await()
        val artistShelves = artist.await()
        val similarArtists = (artists(relatedShelves) + artists(artistShelves))
            .filter { a -> track.artists.none { it.id == a.id } }.distinctBy { it.id }.take(SIMILAR_ARTISTS)
        val similar = similarArtists.map { a ->
            async {
                source("similar artist", id) {
                    ext.getIf<ArtistClient, List<Shelf>> { loadFeed(a).firstPage() }.getOrThrow().orEmpty()
                }.let { tracks(it).take(PER_SIMILAR_ARTIST) }
            }
        }
        radio.await() +
            tracks(relatedShelves).take(PER_SOURCE).mapIndexed { i, t -> MixCandidate(id, t, MixSource.Related, i) } +
            tracks(artistShelves).take(PER_SOURCE).mapIndexed { i, t -> MixCandidate(id, t, MixSource.Artist, i) } +
            similar.flatMap { it.await() }.mapIndexed { i, t -> MixCandidate(id, t, MixSource.SimilarArtist, i / similarArtists.size.coerceAtLeast(1)) }
    }

    /** History tracks linked to the mix by artist or genre (familiar picks), from installed extensions only. */
    private fun historyCandidates(plays: List<HistoryEntry>, s: TrackMixSession): List<MixCandidate> {
        val installed = musicExtensions().filter { it.isEnabled }.map { it.id }.toSet()
        val artists = s.relatedArtists
        val genres = s.relatedGenres
        return plays.asSequence().filter { it.item.extensionId in installed }.map { it.item }
            .distinctBy { it.extensionId + it.track.id }
            .filter { item ->
                val f = TrackFeatures.of(item.track)
                f.artists.any { it in artists } || f.genres.any { it in genres }
            }
            .take(PER_SOURCE)
            .mapIndexed { i, item -> MixCandidate(item.extensionId, item.track, MixSource.History, i) }.toList()
    }

    private suspend fun <T> source(name: String, extensionId: String, block: suspend () -> List<T>): List<T> = try {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) { block() } ?: emptyList<T>().also { log.info("TrackMix: {} of {} timed out", name, extensionId) }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        log.info("TrackMix: {} of {} unavailable: {}", name, extensionId, e.message)
        emptyList()
    }

    private suspend fun <T : Any> Feed<T>.firstPage(): List<T> = pagedDataOfFirst().loadPage(null).data

    private fun tracks(shelves: List<Shelf>): List<Track> = shelves.flatMap { shelf ->
        when (shelf) {
            is Shelf.Lists.Tracks -> shelf.list
            is Shelf.Lists.Items -> shelf.list.filterIsInstance<Track>()
            is Shelf.Item -> listOfNotNull(shelf.media as? Track)
            else -> emptyList()
        }
    }

    private fun artists(shelves: List<Shelf>): List<Artist> = shelves.flatMap { shelf ->
        when (shelf) {
            is Shelf.Lists.Items -> shelf.list.filterIsInstance<Artist>()
            is Shelf.Item -> listOfNotNull(shelf.media as? Artist)
            else -> emptyList<EchoMediaItem>()
        }
    }.filterIsInstance<Artist>()

    companion object {
        const val BATCH = 10
        /** Refill when fewer mix tracks than this are left after the current one. */
        const val REFILL_AT = 3
        private const val PER_SOURCE = 60
        private const val SIMILAR_ARTISTS = 4
        private const val PER_SIMILAR_ARTIST = 10
        private const val LOCAL_LIMIT = 300
        private const val SOURCE_TIMEOUT_MS = 20_000L
    }
}
