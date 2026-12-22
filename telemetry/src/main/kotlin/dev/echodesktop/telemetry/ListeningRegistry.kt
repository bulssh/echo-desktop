package dev.echodesktop.telemetry

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.Playlist
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.telemetry.TrackUids
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

/** Writes the lasting listening registry (see [ListeningSchema]). Runs on the writer thread. */
internal object ListeningRegistry {
    fun metadata(track: Track): Map<String, Any?> = mapOf(
        "title" to track.title, "type" to track.type.name, "artists" to track.artists.map { mapOf("id" to it.id, "name" to it.name) },
        "album" to track.album?.let { a ->
            mapOf("id" to a.id, "title" to a.title, "type" to a.type?.name, "artists" to a.artists.map { it.name }, "track_count" to a.trackCount,
                "release_date" to a.releaseDate?.toString(), "label" to a.label)
        },
        "duration_ms" to track.duration, "isrc" to track.isrc, "genres" to track.genres, "release_date" to track.releaseDate?.toString(),
        "track_number" to track.albumOrderNumber, "disc_number" to track.albumDiscNumber, "explicit" to track.isExplicit,
        "description" to track.description?.take(MAX_DESCRIPTION), "has_lyrics_or_subtitles" to track.subtitles.isNotEmpty(),
        "qualities" to track.servers.map { it.title ?: it.quality.toString() },
    )

    private fun cover(image: ImageHolder?): String? = when (image) {
        is ImageHolder.NetworkRequestImageHolder -> Redactor.url(image.request.url)
        is ImageHolder.ResourceUriImageHolder -> image.uri
        else -> null
    }

    fun saveTrack(db: Db, extensionId: String, track: Track, now: Long) {
        val uid = TrackUids.of(extensionId, track.id)
        val json = jsonOf(metadata(track))
        val album = track.album
        val release = track.releaseDate ?: album?.releaseDate
        val path = File(track.id).takeIf { it.isAbsolute }?.path
        val before = db.connection.prepareStatement("SELECT metadata FROM tracks WHERE track_uid=?").use { s ->
            s.bind(listOf(uid)).executeQuery().use { if (it.next()) it.getString(1).orEmpty() else null }
        }
        // A list entry carries less than the full track: known values are never replaced by nothing.
        db.run(
            """INSERT INTO tracks(track_uid, song_uid, source, source_track_id, title, artists, album, album_artists, isrc, duration_ms, genres,
              release_date, release_year, label, explicit, track_number, disc_number, cover, local_path, first_seen_ms, updated_ms, metadata)
              VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
              ON CONFLICT(track_uid) DO UPDATE SET song_uid=CASE WHEN excluded.isrc IS NOT NULL OR tracks.isrc IS NULL THEN excluded.song_uid ELSE tracks.song_uid END,
              title=excluded.title, artists=COALESCE(excluded.artists, artists), album=COALESCE(excluded.album, album),
              album_artists=COALESCE(excluded.album_artists, album_artists), isrc=COALESCE(excluded.isrc, isrc),
              duration_ms=COALESCE(excluded.duration_ms, duration_ms), genres=COALESCE(excluded.genres, genres),
              release_date=COALESCE(excluded.release_date, release_date), release_year=COALESCE(excluded.release_year, release_year),
              label=COALESCE(excluded.label, label), explicit=excluded.explicit, track_number=COALESCE(excluded.track_number, track_number),
              disc_number=COALESCE(excluded.disc_number, disc_number), cover=COALESCE(excluded.cover, cover),
              updated_ms=excluded.updated_ms, metadata=CASE WHEN length(excluded.metadata) >= length(metadata) THEN excluded.metadata ELSE metadata END""",
            uid, TrackUids.canonical(track.title, track.artists.firstOrNull()?.name, track.isrc), extensionId,
            if (path != null) track.id else Redactor.text(track.id), track.title,
            track.artists.joinToString("; ") { it.name }.ifEmpty { null }, album?.title,
            album?.artists?.joinToString("; ") { it.name }?.ifEmpty { null }, track.isrc, track.duration,
            track.genres.joinToString("; ").ifEmpty { null }, release?.toString(), release?.year, album?.label, track.isExplicit,
            track.albumOrderNumber, track.albumDiscNumber, cover(track.cover ?: album?.cover), path, now, now, json,
        )
        if (json != null && json != before && (before == null || json.length >= before.length)) {
            db.run("INSERT INTO track_versions(track_uid, changed_ms, metadata) VALUES(?,?,?)", uid, now, json)
        }
        if (track.artists.isNotEmpty()) {
            db.run("DELETE FROM track_artists WHERE track_uid=?", uid)
            track.artists.forEachIndexed { i, a -> db.run("INSERT INTO track_artists VALUES(?,?,?,?)", uid, i, a.id, a.name) }
        }
        track.genres.distinct().forEach { db.run("INSERT OR IGNORE INTO track_genres VALUES(?,?)", uid, it) }
    }

    /** Written at the first sound, then regularly: a crash loses a few seconds of listening at most. */
    fun saveListen(db: Db, r: PlaybackRecord, machine: String, appVersion: String, sessionId: String, online: Boolean) {
        val at = OffsetDateTime.ofInstant(Instant.ofEpochMilli(r.startedMs), ZoneId.systemDefault())
        db.run(
            """INSERT OR REPLACE INTO listens(listen_id, track_uid, started_ms, ended_ms, local, day, month, year, hour, weekday, listened_ms, duration_ms,
              listened_pct, start_position_ms, end_position_ms, counted, completed, skipped, early_skip, start_reason, end_reason, origin, pauses, seeks,
              source, mode, offline, context_type, context_id, context_title, machine, app_version, session_id)
              VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            r.playbackId, r.trackUid, r.startedMs, r.endedMs, Times.local(r.startedMs), at.toLocalDate(), at.toLocalDate().toString().take(7), at.year, at.hour,
            at.dayOfWeek.value, r.listenedMs, r.durationMs, r.listenedPct?.let { Math.round(it * 10) / 10.0 }, r.startPositionMs, r.positionMs,
            r.counted, r.completed, r.skipped, r.skipped && r.listenedMs < ListeningSchema.COUNTED_MS, r.reason, r.endReason, r.origin, r.pauses, r.seeks,
            r.item.extensionId, r.mode, !online, r.item.context?.let { it::class.simpleName }, r.item.context?.id?.let(Redactor::text), r.item.context?.title,
            machine, appVersion, sessionId,
        )
    }

    fun savePreference(db: Db, kind: String, value: Boolean, extensionId: String, item: EchoMediaItem, now: Long) {
        val artists = when (item) {
            is Track -> item.artists
            is EchoMediaItem.Lists -> if (item is Playlist) item.authors else item.artists
            else -> emptyList()
        }
        db.run("INSERT INTO preferences(at_ms, local, kind, value, item_type, item_id, title, artists, source, track_uid) VALUES(?,?,?,?,?,?,?,?,?,?)",
            now, Times.local(now), kind, value, item::class.simpleName, item.id, item.title, artists.joinToString("; ") { it.name }.ifEmpty { null },
            extensionId, (item as? Track)?.let { TrackUids.of(extensionId, it.id) })
    }

    private const val MAX_DESCRIPTION = 500
}
