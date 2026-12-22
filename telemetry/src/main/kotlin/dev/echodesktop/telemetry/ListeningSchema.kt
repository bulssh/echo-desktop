package dev.echodesktop.telemetry

/**
 * Tables and views of `listening/listening.db`: the lasting registry a Wrapped is computed from.
 * It is separate from the debug journal and never purged by age.
 */
internal object ListeningSchema {
    /** Listened long enough to count as a play: 30 s, or half of a track shorter than a minute. */
    const val COUNTED_MS = 30_000L

    val migrations = listOf(
        """
        CREATE TABLE tracks(
          track_uid TEXT PRIMARY KEY, song_uid TEXT NOT NULL, source TEXT NOT NULL, source_track_id TEXT NOT NULL,
          title TEXT NOT NULL, artists TEXT, album TEXT, album_artists TEXT, isrc TEXT, duration_ms INTEGER,
          genres TEXT, release_date TEXT, release_year INTEGER, label TEXT, explicit INTEGER, track_number INTEGER, disc_number INTEGER,
          cover TEXT, local_path TEXT, first_seen_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL, metadata TEXT
        );
        CREATE INDEX tracks_song ON tracks(song_uid);
        CREATE TABLE track_versions(track_uid TEXT NOT NULL, changed_ms INTEGER NOT NULL, metadata TEXT NOT NULL);
        CREATE INDEX track_versions_track ON track_versions(track_uid, changed_ms);
        CREATE TABLE track_artists(track_uid TEXT NOT NULL, position INTEGER NOT NULL, artist_id TEXT, name TEXT NOT NULL, PRIMARY KEY(track_uid, position));
        CREATE INDEX track_artists_name ON track_artists(name);
        CREATE TABLE track_genres(track_uid TEXT NOT NULL, genre TEXT NOT NULL, PRIMARY KEY(track_uid, genre));
        CREATE TABLE listens(
          listen_id TEXT PRIMARY KEY, track_uid TEXT NOT NULL, started_ms INTEGER NOT NULL, ended_ms INTEGER,
          local TEXT NOT NULL, day TEXT NOT NULL, month TEXT NOT NULL, year INTEGER NOT NULL, hour INTEGER NOT NULL, weekday INTEGER NOT NULL,
          listened_ms INTEGER NOT NULL, duration_ms INTEGER, listened_pct REAL, start_position_ms INTEGER, end_position_ms INTEGER,
          counted INTEGER NOT NULL, completed INTEGER NOT NULL, skipped INTEGER NOT NULL, early_skip INTEGER NOT NULL,
          start_reason TEXT, end_reason TEXT, origin TEXT, pauses INTEGER, seeks INTEGER,
          source TEXT, mode TEXT, offline INTEGER, context_type TEXT, context_id TEXT, context_title TEXT,
          machine TEXT, app_version TEXT, session_id TEXT
        );
        CREATE INDEX listens_time ON listens(started_ms);
        CREATE INDEX listens_track ON listens(track_uid, started_ms);
        CREATE INDEX listens_year ON listens(year, month);
        CREATE TABLE preferences(id INTEGER PRIMARY KEY, at_ms INTEGER NOT NULL, local TEXT NOT NULL, kind TEXT NOT NULL, value INTEGER NOT NULL,
          item_type TEXT, item_id TEXT, title TEXT, artists TEXT, source TEXT, track_uid TEXT)
        """,
    )

    val exported = listOf("listens", "tracks", "track_versions", "track_artists", "track_genres", "preferences")

    private const val TOTALS = """COUNT(*) AS starts, SUM(l.counted) AS plays, ROUND(SUM(l.listened_ms) / 60000.0, 1) AS minutes,
              COUNT(DISTINCT CASE WHEN l.counted THEN t.song_uid END) AS songs,
              COUNT(DISTINCT CASE WHEN l.counted THEN a.name END) AS artists,
              COUNT(DISTINCT CASE WHEN l.counted THEN t.album || '|' || COALESCE(a.name, '') END) AS albums,
              SUM(l.completed) AS completed, SUM(l.skipped) AS skipped, SUM(l.early_skip) AS early_skips,
              ROUND(100.0 * SUM(l.completed) / COUNT(*), 1) AS completion_pct, COUNT(DISTINCT l.day) AS active_days,
              ROUND(SUM(CASE WHEN l.mode = 'download' OR l.mode = 'local' THEN l.listened_ms ELSE 0 END) / 60000.0, 1) AS local_minutes,
              ROUND(SUM(CASE WHEN l.offline THEN l.listened_ms ELSE 0 END) / 60000.0, 1) AS offline_minutes
            FROM listens l JOIN tracks t USING(track_uid) LEFT JOIN track_artists a ON a.track_uid = l.track_uid AND a.position = 0"""

    val views = linkedMapOf(
        "w_listens" to ("Toutes les écoutes avec leurs métadonnées, une ligne par écoute (la table à donner à un tableur ou à un LLM)" to """
            SELECT l.local, l.day, l.hour, l.weekday, t.title, t.artists, t.album, t.genres, t.release_year,
              ROUND(l.listened_ms / 1000.0) AS listened_s, ROUND(t.duration_ms / 1000.0) AS duration_s, l.listened_pct,
              l.counted, l.completed, l.skipped, l.early_skip, l.start_reason, l.end_reason, l.source, l.mode, l.offline,
              l.context_type, l.context_title, t.isrc, t.song_uid, l.track_uid, l.listen_id
            FROM listens l JOIN tracks t USING(track_uid) ORDER BY l.started_ms DESC"""),
        "w_years" to ("Bilan par année" to "SELECT l.year, $TOTALS GROUP BY 1 ORDER BY 1 DESC"),
        "w_months" to ("Bilan par mois" to "SELECT l.month, $TOTALS GROUP BY 1 ORDER BY 1 DESC"),
        "w_days" to ("Bilan par jour" to "SELECT l.day, $TOTALS GROUP BY 1 ORDER BY 1 DESC"),
        "w_top_songs" to ("Titres les plus écoutés par année (toutes sources confondues)" to """
            SELECT l.year, MAX(t.title) AS title, MAX(t.artists) AS artists, SUM(l.counted) AS plays, ROUND(SUM(l.listened_ms) / 60000.0, 1) AS minutes,
              SUM(l.completed) AS completed, SUM(l.skipped) AS skipped, MIN(l.local) AS first_listen, MAX(l.local) AS last_listen, t.song_uid
            FROM listens l JOIN tracks t USING(track_uid) GROUP BY l.year, t.song_uid HAVING plays > 0 ORDER BY l.year DESC, plays DESC, minutes DESC"""),
        "w_top_artists" to ("Artistes les plus écoutés par année" to """
            SELECT l.year, a.name AS artist, SUM(l.counted) AS plays, ROUND(SUM(l.listened_ms) / 60000.0, 1) AS minutes,
              COUNT(DISTINCT t.song_uid) AS songs, MIN(l.local) AS first_listen
            FROM listens l JOIN tracks t USING(track_uid) JOIN track_artists a USING(track_uid)
            GROUP BY l.year, a.name HAVING plays > 0 ORDER BY l.year DESC, plays DESC, minutes DESC"""),
        "w_top_albums" to ("Albums les plus écoutés par année" to """
            SELECT l.year, t.album, MAX(COALESCE(t.album_artists, t.artists)) AS artists, SUM(l.counted) AS plays, ROUND(SUM(l.listened_ms) / 60000.0, 1) AS minutes
            FROM listens l JOIN tracks t USING(track_uid) WHERE t.album IS NOT NULL
            GROUP BY l.year, t.album, COALESCE(t.album_artists, t.artists) HAVING plays > 0 ORDER BY l.year DESC, plays DESC, minutes DESC"""),
        "w_top_genres" to ("Genres les plus écoutés par année" to """
            SELECT l.year, g.genre, SUM(l.counted) AS plays, ROUND(SUM(l.listened_ms) / 60000.0, 1) AS minutes
            FROM listens l JOIN track_genres g USING(track_uid) GROUP BY 1, 2 HAVING plays > 0 ORDER BY 1 DESC, 3 DESC"""),
        "w_decades" to ("Décennies de sortie des titres écoutés" to """
            SELECT l.year, (t.release_year / 10) * 10 AS decade, SUM(l.counted) AS plays, ROUND(SUM(l.listened_ms) / 60000.0, 1) AS minutes
            FROM listens l JOIN tracks t USING(track_uid) WHERE t.release_year IS NOT NULL GROUP BY 1, 2 ORDER BY 1 DESC, 3 DESC"""),
        "w_hours" to ("Heures de la journée et jours de la semaine (1 = lundi)" to """
            SELECT year, weekday, hour, SUM(counted) AS plays, ROUND(SUM(listened_ms) / 60000.0, 1) AS minutes
            FROM listens GROUP BY 1, 2, 3 ORDER BY 1 DESC, 5 DESC"""),
        "w_discoveries" to ("Première écoute de chaque titre et de son artiste" to """
            WITH firsts AS (SELECT t.song_uid, MIN(l.started_ms) AS first_ms, MAX(t.title) AS title, MAX(t.artists) AS artists, MAX(a.name) AS artist
                FROM listens l JOIN tracks t USING(track_uid) LEFT JOIN track_artists a ON a.track_uid = l.track_uid AND a.position = 0
                WHERE l.counted GROUP BY t.song_uid)
            SELECT date(first_ms / 1000, 'unixepoch', 'localtime') AS day, title, artists,
              first_ms = MIN(first_ms) OVER (PARTITION BY artist) AS new_artist, song_uid FROM firsts ORDER BY first_ms DESC"""),
        "w_rediscoveries" to ("Titres réécoutés après au moins 30 jours" to """
            WITH plays AS (SELECT t.song_uid, t.title, t.artists, l.started_ms, l.local,
                LAG(l.started_ms) OVER (PARTITION BY t.song_uid ORDER BY l.started_ms) AS before_ms
                FROM listens l JOIN tracks t USING(track_uid) WHERE l.counted)
            SELECT local, title, artists, CAST((started_ms - before_ms) / 86400000 AS INTEGER) AS days_since, song_uid
            FROM plays WHERE started_ms - before_ms >= 2592000000 ORDER BY started_ms DESC"""),
        "w_streaks" to ("Séries de jours d'écoute consécutifs" to """
            WITH days AS (SELECT DISTINCT day FROM listens WHERE counted),
              groups AS (SELECT day, julianday(day) - ROW_NUMBER() OVER (ORDER BY day) AS g FROM days)
            SELECT MIN(day) AS from_day, MAX(day) AS to_day, COUNT(*) AS days FROM groups GROUP BY g ORDER BY days DESC, from_day DESC"""),
        "w_sessions" to ("Sessions d'écoute (coupées après 30 minutes de silence), les plus longues d'abord" to """
            WITH gaps AS (SELECT *, started_ms - LAG(COALESCE(ended_ms, started_ms + listened_ms)) OVER (ORDER BY started_ms) AS gap FROM listens),
              numbered AS (SELECT *, SUM(CASE WHEN gap IS NULL OR gap > 1800000 THEN 1 ELSE 0 END) OVER (ORDER BY started_ms ROWS UNBOUNDED PRECEDING) AS n FROM gaps)
            SELECT MIN(local) AS started, ROUND(SUM(listened_ms) / 60000.0, 1) AS minutes, SUM(counted) AS plays, SUM(skipped) AS skipped
            FROM numbered GROUP BY n ORDER BY minutes DESC"""),
        "w_repeats" to ("Titres le plus répétés dans une même journée" to """
            SELECT l.day, MAX(t.title) AS title, MAX(t.artists) AS artists, SUM(l.counted) AS plays, t.song_uid
            FROM listens l JOIN tracks t USING(track_uid) GROUP BY l.day, t.song_uid HAVING plays > 1 ORDER BY plays DESC, l.day DESC"""),
        "w_first_of_year" to ("Premier titre écouté de chaque année" to """
            SELECT year, local, title, artists FROM (SELECT l.year, l.local, t.title, t.artists,
              ROW_NUMBER() OVER (PARTITION BY l.year ORDER BY l.started_ms) AS n FROM listens l JOIN tracks t USING(track_uid) WHERE l.counted)
            WHERE n = 1 ORDER BY year DESC"""),
        "w_sources" to ("Temps par source et par mode (local, téléchargé, streaming, radio)" to """
            SELECT year, source, mode, SUM(counted) AS plays, ROUND(SUM(listened_ms) / 60000.0, 1) AS minutes,
              ROUND(100.0 * SUM(skipped) / COUNT(*), 1) AS skip_pct FROM listens GROUP BY 1, 2, 3 ORDER BY 1 DESC, 5 DESC"""),
        "w_contexts" to ("Temps par contexte (playlist, album, radio…)" to """
            SELECT year, COALESCE(context_type, 'none') AS context_type, context_title, SUM(counted) AS plays, ROUND(SUM(listened_ms) / 60000.0, 1) AS minutes
            FROM listens GROUP BY 1, 2, 3 ORDER BY 1 DESC, 5 DESC"""),
        "w_preferences" to ("Likes, ajouts, playlists, téléchargements, partages" to
            "SELECT local, kind, value, item_type, title, artists, source, track_uid, item_id FROM preferences ORDER BY at_ms DESC"),
    )
}
