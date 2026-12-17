package dev.echodesktop.core.playback.mix

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/** Tuning of TrackMix. The defaults follow the design in docs/TRACKMIX.md. */
data class TrackMixConfig(
    /** A shared artist must not come back before this many other picks. */
    val artistGap: Int = 3,
    /** Same for albums. */
    val albumGap: Int = 4,
    /** Softmax temperature: lower = more predictable, higher = more varied. */
    val temperature: Double = 0.12,
    /** Number of best candidates the next pick is sampled from. */
    val topK: Int = 20,
    /** Score multiplier for tracks already played often (keeps the mix a discovery radio). */
    val discoveryPenalty: Double = 0.7,
    /** Plays in the history from which a track counts as "played often". */
    val favouriteThreshold: Int = 3,
    /** A track skipped before this point is negative feedback. */
    val skipThresholdMs: Long = 30_000,
    /** When the same song exists as a local file and on a service, play the file. */
    val preferLocal: Boolean = true,
    val localExtensionId: String = "offline",
)

/**
 * Pure state and scoring of one TrackMix: the desktop take on Deezer's "Track Mix" without a
 * catalog-wide embedding model. Candidates come from the extensions (radio, related, artists),
 * the local library and the history; this class ranks them with a hybrid score
 * (source trust, artist graph, genres, era, personal affinity, session feedback), applies the
 * artist/album cooldowns and samples the next track with a temperature softmax.
 *
 * Not thread-safe: the caller serializes access.
 */
class TrackMixSession(
    val seed: MixCandidate,
    private val config: TrackMixConfig = TrackMixConfig(),
    /** Normalized track key -> plays, and normalized artist -> plays, from the listening history. */
    private val trackPlays: Map<String, Int> = emptyMap(),
    private val artistPlays: Map<String, Int> = emptyMap(),
    private val random: Random = Random.Default,
) {
    private val pool = LinkedHashMap<String, Entry>()
    private val played = mutableListOf(seed)
    private val playedKeys = mutableSetOf(seed.features.key)
    private val skippedKeys = mutableSetOf<String>()
    private val skippedArtists = mutableMapOf<String, Int>()
    private val skippedGenres = mutableMapOf<String, Int>()
    private val accepted = mutableListOf<MixCandidate>()
    private val expanded = mutableSetOf(seed.features.key)

    /** Artists the sources associate with the seed (collaborative signal), 0..1. */
    private val neighbourArtists = mutableMapOf<String, Int>()
    private val maxArtistPlays = (artistPlays.values.maxOrNull() ?: 0).coerceAtLeast(1)

    private class Entry(var best: MixCandidate, val sources: MutableSet<MixSource>, var sourceScore: Double)

    /** Candidates not played yet. */
    val available: Int get() = pool.size

    /** Artists already associated with the mix (seed, neighbours, accepted picks), for providers. */
    val relatedArtists: Set<String>
        get() = seed.features.artists + neighbourArtists.entries.sortedByDescending { it.value }.take(30).map { it.key } +
            accepted.flatMap { it.features.artists }

    val relatedGenres: Set<String> get() = seed.features.genres + accepted.flatMap { it.features.genres }

    fun addCandidates(candidates: List<MixCandidate>) {
        for (c in candidates) {
            val f = c.features
            if (f.key.startsWith("|") || f.key in playedKeys || f.key in skippedKeys) continue
            if (c.source == MixSource.Radio || c.source == MixSource.Related || c.source == MixSource.SimilarArtist) {
                f.artists.forEach { neighbourArtists[it] = (neighbourArtists[it] ?: 0) + 1 }
            }
            val score = c.source.prior / (1.0 + c.rank / 25.0)
            val entry = pool[f.key]
            if (entry == null) {
                pool[f.key] = Entry(c, mutableSetOf(c.source), score)
            } else {
                entry.sources += c.source
                if (score > entry.sourceScore) entry.sourceScore = score
                if (prefer(c, entry.best)) entry.best = c
            }
        }
    }

    /** The same song from several places: keep the local file when configured, else the best ranked. */
    private fun prefer(new: MixCandidate, old: MixCandidate): Boolean {
        if (config.preferLocal) {
            val newLocal = new.extensionId == config.localExtensionId
            val oldLocal = old.extensionId == config.localExtensionId
            if (newLocal != oldLocal) return newLocal
        }
        if (new.extensionId == seed.extensionId && old.extensionId != seed.extensionId) return true
        return new.source.prior > old.source.prior
    }

    /** Hybrid score of a candidate in the current session state (higher is better, about 0..1). */
    fun score(c: MixCandidate): Double {
        val f = c.features
        val entry = pool[f.key]
        val source = (entry?.sourceScore ?: (c.source.prior / (1.0 + c.rank / 25.0))) +
            0.08 * ((entry?.sources?.size ?: 1) - 1).coerceAtMost(3)
        val maxNeighbour = (neighbourArtists.values.maxOrNull() ?: 0).coerceAtLeast(1)
        val artist = when {
            f.artists.any { it in seed.features.artists } -> 1.0
            else -> (f.artists.maxOfOrNull { neighbourArtists[it] ?: 0 } ?: 0).toDouble() / maxNeighbour * 0.8
        }
        val genre = jaccard(f.genres, seed.features.genres)
        val y1 = f.year
        val y2 = seed.features.year
        val year = if (y1 != null && y2 != null) (1.0 - abs(y1 - y2) / 15.0).coerceAtLeast(0.0) else 0.3
        val affinity = (f.artists.maxOfOrNull { artistPlays[it] ?: 0 } ?: 0).let { ln(1.0 + it) / ln(1.0 + maxArtistPlays) }
        val context = accepted.takeLast(3).takeIf { it.isNotEmpty() }?.let { recent ->
            recent.map { r -> 0.6 * jaccard(f.artists, r.features.artists) + 0.4 * jaccard(f.genres, r.features.genres) }.average()
        } ?: 0.0
        val skipPenalty = (f.artists.sumOf { skippedArtists[it] ?: 0 } * 0.25).coerceAtMost(0.6) +
            (f.genres.sumOf { skippedGenres[it] ?: 0 } * 0.04).coerceAtMost(0.2)
        var score = 0.35 * source + 0.25 * artist + 0.15 * genre + 0.05 * year + 0.10 * affinity + 0.10 * context - skipPenalty
        if ((trackPlays[f.key] ?: 0) >= config.favouriteThreshold) score *= config.discoveryPenalty
        return score
    }

    /** Picks the next track, or null when the pool is empty. Relaxes the cooldowns before giving up. */
    fun next(): MixCandidate? {
        if (pool.isEmpty()) return null
        val gaps = listOf(config.artistGap to config.albumGap, config.artistGap / 2 to config.albumGap / 2, 0 to 0)
        for ((artistGap, albumGap) in gaps) {
            val recentArtists = played.takeLast(artistGap).flatMap { it.features.artists }.toSet()
            val recentAlbums = played.takeLast(albumGap).mapNotNull { it.features.album }.toSet()
            val eligible = pool.values.filter { e ->
                val f = e.best.features
                f.artists.none { it in recentArtists } && (f.album == null || f.album !in recentAlbums)
            }
            if (eligible.isEmpty()) continue
            val shortlist = eligible.map { it.best to score(it.best) }.sortedByDescending { it.second }.take(config.topK)
            val chosen = sample(shortlist)
            pool.remove(chosen.features.key)
            played += chosen
            playedKeys += chosen.features.key
            return chosen
        }
        return null
    }

    fun nextBatch(size: Int): List<MixCandidate> = generateSequence { next() }.take(size).toList()

    private fun sample(scored: List<Pair<MixCandidate, Double>>): MixCandidate {
        val max = scored.maxOf { it.second }
        val t = config.temperature.coerceAtLeast(1e-4)
        val weights = scored.map { exp((it.second - max) / t) }
        var r = random.nextDouble() * weights.sum()
        scored.forEachIndexed { i, (c, _) ->
            r -= weights[i]
            if (r <= 0) return c
        }
        return scored.last().first
    }

    /** The user skipped [c] early: avoid its artists and, a little, its genres from now on. */
    fun onSkipped(c: MixCandidate) {
        val f = c.features
        skippedKeys += f.key
        f.artists.forEach { skippedArtists[it] = (skippedArtists[it] ?: 0) + 1 }
        f.genres.forEach { skippedGenres[it] = (skippedGenres[it] ?: 0) + 1 }
        accepted.removeAll { it.features.key == f.key }
    }

    /** [c] was listened to: it steers the mix (context) and becomes a seed for the next refill. */
    fun onCompleted(c: MixCandidate) {
        if (c.features.key in skippedKeys) return
        accepted += c
        if (accepted.size > 20) accepted.removeAt(0)
    }

    /**
     * Track to fetch more candidates from: the latest listened pick not expanded yet (the mix
     * drifts with what the user keeps), else the seed again.
     */
    fun nextExpansionSeed(): MixCandidate {
        val pick = accepted.lastOrNull { it.features.key !in expanded } ?: seed
        expanded += pick.features.key
        return pick
    }

    companion object {
        fun jaccard(a: Set<String>, b: Set<String>): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val inter = a.count { it in b }
            return inter.toDouble() / (a.size + b.size - inter)
        }
    }
}
