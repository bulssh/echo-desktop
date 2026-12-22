package dev.echodesktop.telemetry

/** Tables and views of `dev-telemetry/telemetry.db` (the purgeable debug journal). Never edit a released migration: add one. */
internal object DebugSchema {
    val migrations = listOf(
        """
        CREATE TABLE sessions(
          session_id TEXT PRIMARY KEY, install_id TEXT NOT NULL, launch_number INTEGER, pid INTEGER,
          started_ms INTEGER NOT NULL, started_local TEXT NOT NULL, timezone TEXT,
          ended_ms INTEGER, end_reason TEXT, last_seen_ms INTEGER,
          app_version TEXT, previous_version TEXT, launch_source TEXT, windows_uptime_s INTEGER,
          machine TEXT, user_name TEXT, os TEXT, java TEXT,
          foreground_ms INTEGER DEFAULT 0, background_ms INTEGER DEFAULT 0, hidden_ms INTEGER DEFAULT 0,
          first_frame_ms INTEGER, ready_ms INTEGER,
          events_written INTEGER DEFAULT 0, events_dropped INTEGER DEFAULT 0,
          tracer_cpu_pct REAL, tracer_write_ms_max REAL
        );
        CREATE INDEX sessions_started ON sessions(started_ms);
        CREATE TABLE session_details(session_id TEXT NOT NULL, kind TEXT NOT NULL, at_ms INTEGER NOT NULL, json TEXT NOT NULL,
          PRIMARY KEY(session_id, kind));
        CREATE TABLE events(
          id INTEGER PRIMARY KEY, session_id TEXT NOT NULL, seq INTEGER NOT NULL,
          ts_ms INTEGER NOT NULL, utc TEXT NOT NULL, local TEXT NOT NULL, mono_ms INTEGER NOT NULL,
          category TEXT NOT NULL, name TEXT NOT NULL, version INTEGER NOT NULL, severity TEXT NOT NULL,
          origin TEXT, screen TEXT, window_state TEXT, player_state TEXT, position_ms INTEGER,
          playback_id TEXT, track_uid TEXT, request_id TEXT, ui_action_id TEXT, queue_op_id TEXT,
          download_id TEXT, extension_op_id TEXT, experiment_id TEXT,
          ok INTEGER, duration_ms INTEGER, thread TEXT, message TEXT, error_type TEXT, stack TEXT, props TEXT
        );
        CREATE INDEX events_session ON events(session_id, seq);
        CREATE INDEX events_name ON events(name, ts_ms);
        CREATE INDEX events_time ON events(ts_ms);
        CREATE INDEX events_playback ON events(playback_id) WHERE playback_id IS NOT NULL;
        CREATE INDEX events_errors ON events(ts_ms) WHERE severity='error';
        CREATE TABLE samples(
          id INTEGER PRIMARY KEY, session_id TEXT NOT NULL, ts_ms INTEGER NOT NULL, local TEXT NOT NULL, elapsed_s REAL NOT NULL,
          period_ms INTEGER, window_state TEXT, screen TEXT, features TEXT, player_state TEXT, playback_id TEXT,
          cpu_core_pct REAL, cpu_machine_pct REAL, system_cpu_pct REAL,
          ram_mb REAL, private_mb REAL, peak_ram_mb REAL, heap_used_mb REAL, heap_committed_mb REAL, heap_max_mb REAL,
          non_heap_mb REAL, metaspace_mb REAL, code_cache_mb REAL, direct_mb REAL, classes INTEGER, alloc_mb_s REAL,
          gc_count INTEGER, gc_ms INTEGER, gc_pause_max_ms REAL,
          threads INTEGER, handles INTEGER, gdi_objects INTEGER, user_objects INTEGER,
          net_received_kb_s REAL, net_sent_kb_s REAL, engine_kb_s REAL, disk_read_kb_s REAL, disk_write_kb_s REAL, disk_free_gb REAL,
          fps REAL, frame_p50_ms REAL, frame_p95_ms REAL, frame_max_ms REAL, frames_slow INTEGER, ui_latency_ms REAL,
          on_battery INTEGER, battery_pct INTEGER, power_mw INTEGER, windows_saver INTEGER, eco_mode INTEGER,
          tracer_cpu_pct REAL, tracer_queue INTEGER
        );
        CREATE INDEX samples_session ON samples(session_id, ts_ms);
        CREATE INDEX samples_time ON samples(ts_ms);
        CREATE TABLE thread_samples(session_id TEXT NOT NULL, ts_ms INTEGER NOT NULL, thread TEXT NOT NULL, cpu_core_pct REAL NOT NULL);
        CREATE INDEX thread_samples_session ON thread_samples(session_id, ts_ms);
        CREATE TABLE playbacks(
          playback_id TEXT PRIMARY KEY, session_id TEXT NOT NULL, track_uid TEXT NOT NULL, started_ms INTEGER NOT NULL, local TEXT NOT NULL,
          title TEXT, artists TEXT, album TEXT, source TEXT, mode TEXT, start_reason TEXT, origin TEXT, end_reason TEXT, state TEXT,
          duration_ms INTEGER, start_position_ms INTEGER, end_position_ms INTEGER, listened_ms INTEGER, listened_pct REAL,
          paused_ms INTEGER, buffering_ms INTEGER, stalled_ms INTEGER, stalls INTEGER, pauses INTEGER, seeks INTEGER,
          resolve_ms INTEGER, first_sound_ms INTEGER, retries INTEGER, errors INTEGER, last_error TEXT,
          codec TEXT, bitrate_kbps INTEGER, sample_rate_hz INTEGER, quality TEXT, volume INTEGER, speed REAL, app_version TEXT
        );
        CREATE INDEX playbacks_session ON playbacks(session_id, started_ms);
        CREATE INDEX playbacks_time ON playbacks(started_ms);
        CREATE TABLE heartbeats(playback_id TEXT NOT NULL, session_id TEXT NOT NULL, ts_ms INTEGER NOT NULL, state TEXT, position_ms INTEGER,
          buffered_ms INTEGER, engine_kb_s REAL, volume INTEGER, window_state TEXT, properties TEXT);
        CREATE INDEX heartbeats_playback ON heartbeats(playback_id, ts_ms);
        CREATE INDEX heartbeats_time ON heartbeats(ts_ms);
        CREATE TABLE logs(id INTEGER PRIMARY KEY, session_id TEXT NOT NULL, ts_ms INTEGER NOT NULL, local TEXT NOT NULL, source TEXT NOT NULL,
          level TEXT NOT NULL, logger TEXT, thread TEXT, playback_id TEXT, message TEXT NOT NULL, stack TEXT);
        CREATE INDEX logs_session ON logs(session_id, ts_ms);
        CREATE INDEX logs_time ON logs(ts_ms);
        CREATE TABLE snapshots(id INTEGER PRIMARY KEY, session_id TEXT NOT NULL, ts_ms INTEGER NOT NULL, local TEXT NOT NULL, reason TEXT NOT NULL,
          playback_id TEXT, content TEXT NOT NULL);
        CREATE INDEX snapshots_session ON snapshots(session_id, ts_ms);
        CREATE INDEX snapshots_time ON snapshots(ts_ms)
        """,
    )

    /** Tables with a time column, cleared by age. `sessions` and `session_details` follow their events. */
    val timed = listOf("events", "samples", "thread_samples", "heartbeats", "logs", "snapshots")

    val exported = listOf("sessions", "session_details", "playbacks", "events", "samples", "thread_samples", "heartbeats", "logs", "snapshots")

    /** Ready-made analyses: created again at each start, so they can change without a migration. */
    val views = linkedMapOf(
        "v_sessions" to ("Une ligne par lancement : durée, démarrage, titres, sauts, erreurs, ressources moyennes" to """
            SELECT s.session_id, s.started_local, s.app_version, s.launch_source, s.end_reason,
              ROUND((COALESCE(s.ended_ms, s.last_seen_ms, s.started_ms) - s.started_ms) / 60000.0, 1) AS minutes,
              s.first_frame_ms, s.ready_ms,
              (SELECT COUNT(*) FROM playbacks p WHERE p.session_id = s.session_id) AS playbacks,
              (SELECT ROUND(SUM(listened_ms) / 60000.0, 1) FROM playbacks p WHERE p.session_id = s.session_id) AS listened_min,
              (SELECT COUNT(*) FROM playbacks p WHERE p.session_id = s.session_id AND p.end_reason LIKE 'skip%') AS skips,
              (SELECT COUNT(*) FROM events e WHERE e.session_id = s.session_id AND e.severity = 'error') AS errors,
              (SELECT ROUND(AVG(cpu_core_pct), 1) FROM samples x WHERE x.session_id = s.session_id) AS cpu_core_pct,
              (SELECT ROUND(AVG(ram_mb)) FROM samples x WHERE x.session_id = s.session_id) AS ram_mb,
              ROUND(s.foreground_ms / 60000.0, 1) AS foreground_min, ROUND(s.background_ms / 60000.0, 1) AS background_min,
              ROUND(s.hidden_ms / 60000.0, 1) AS hidden_min, s.events_written, s.events_dropped, s.tracer_cpu_pct
            FROM sessions s ORDER BY s.started_ms DESC"""),
        "v_playbacks" to ("Toutes les lectures : temps jusqu'au premier son, coupures, raison de fin" to
            "SELECT * FROM playbacks ORDER BY started_ms DESC"),
        "v_errors" to ("Erreurs regroupées, de la plus récente à la plus ancienne" to """
            SELECT MAX(local) AS last_seen, COUNT(*) AS times, name, error_type, message, MAX(session_id) AS session_id
            FROM events WHERE severity = 'error' GROUP BY name, error_type, message ORDER BY MAX(ts_ms) DESC"""),
        "v_errors_per_hour" to ("Nombre d'erreurs par heure et par version" to """
            SELECT substr(e.local, 1, 13) AS hour, s.app_version, e.category, COUNT(*) AS errors
            FROM events e JOIN sessions s USING(session_id) WHERE e.severity = 'error' GROUP BY 1, 2, 3 ORDER BY 1 DESC"""),
        "v_startup" to ("Temps de démarrage de chaque lancement, étape par étape, et écart avec le précédent" to """
            SELECT s.started_local, s.app_version, s.launch_source, json_extract(e.props, '$.step') AS step, e.duration_ms AS ms,
              e.duration_ms - LAG(e.duration_ms) OVER (PARTITION BY json_extract(e.props, '$.step') ORDER BY s.started_ms) AS change_ms
            FROM events e JOIN sessions s USING(session_id) WHERE e.name = 'app.startup_step' ORDER BY s.started_ms DESC, e.duration_ms"""),
        "v_first_sound" to ("Délai avant le premier son par version, source et mode" to """
            SELECT app_version, source, mode, COUNT(*) AS playbacks, ROUND(AVG(first_sound_ms)) AS avg_ms, MAX(first_sound_ms) AS max_ms,
              SUM(stalls) AS stalls, SUM(errors) AS errors, SUM(end_reason LIKE 'skip%') AS skips
            FROM playbacks WHERE first_sound_ms IS NOT NULL GROUP BY 1, 2, 3 ORDER BY 1 DESC, 4 DESC"""),
        "v_cost_by_screen" to ("Processeur, mémoire et énergie par écran, fonctions actives et état de la fenêtre" to """
            SELECT screen, window_state, features, player_state, COUNT(*) AS samples, ROUND(AVG(cpu_core_pct), 1) AS cpu_core_pct,
              ROUND(MAX(cpu_core_pct), 1) AS cpu_max_pct, ROUND(AVG(ram_mb)) AS ram_mb, ROUND(AVG(fps), 1) AS fps,
              ROUND(AVG(frame_p95_ms), 1) AS frame_p95_ms, ROUND(AVG(CASE WHEN on_battery = 1 AND power_mw < 0 THEN -power_mw END)) AS battery_mw
            FROM samples GROUP BY 1, 2, 3, 4 ORDER BY AVG(cpu_core_pct) DESC"""),
        "v_cost_by_version" to ("Ressources moyennes par version, pour comparer deux builds" to """
            SELECT s.app_version, x.window_state, x.player_state, COUNT(*) AS samples, ROUND(AVG(x.cpu_core_pct), 1) AS cpu_core_pct,
              ROUND(AVG(x.ram_mb)) AS ram_mb, ROUND(AVG(x.heap_used_mb)) AS heap_mb, ROUND(AVG(x.frame_p95_ms), 1) AS frame_p95_ms,
              ROUND(AVG(CASE WHEN x.on_battery = 1 AND x.power_mw < 0 THEN -x.power_mw END)) AS battery_mw
            FROM samples x JOIN sessions s USING(session_id) GROUP BY 1, 2, 3 ORDER BY 1 DESC, 4 DESC"""),
        "v_threads" to ("Fils d'exécution les plus actifs" to """
            SELECT s.app_version, t.thread, COUNT(*) AS samples, ROUND(AVG(t.cpu_core_pct), 2) AS cpu_core_pct, ROUND(MAX(t.cpu_core_pct), 1) AS max_pct
            FROM thread_samples t JOIN sessions s USING(session_id) GROUP BY 1, 2 ORDER BY 1 DESC, SUM(t.cpu_core_pct) DESC"""),
        "v_extensions" to ("Appels aux extensions : nombre, échecs, latence" to """
            WITH calls AS (SELECT json_extract(props, '$.extension') AS extension, json_extract(props, '$.operation') AS operation,
                duration_ms, ok, PERCENT_RANK() OVER (PARTITION BY json_extract(props, '$.extension'), json_extract(props, '$.operation')
                ORDER BY duration_ms) AS rank FROM events WHERE name = 'extension.call')
            SELECT extension, operation, COUNT(*) AS calls, SUM(ok = 0) AS failures, ROUND(100.0 * SUM(ok = 0) / COUNT(*), 1) AS failure_pct,
              MIN(CASE WHEN rank >= 0.5 THEN duration_ms END) AS p50_ms, MIN(CASE WHEN rank >= 0.95 THEN duration_ms END) AS p95_ms, MAX(duration_ms) AS max_ms
            FROM calls GROUP BY 1, 2 ORDER BY 3 DESC"""),
        "v_network" to ("Requêtes par hôte : nombre, échecs, latence, octets" to """
            SELECT json_extract(props, '$.host') AS host, json_extract(props, '$.purpose') AS purpose, COUNT(*) AS requests, SUM(ok = 0) AS failures,
              ROUND(AVG(duration_ms)) AS avg_ms, MAX(duration_ms) AS max_ms, ROUND(AVG(json_extract(props, '$.ttfb_ms'))) AS ttfb_ms,
              ROUND(SUM(json_extract(props, '$.received_bytes')) / 1048576.0, 2) AS received_mb
            FROM events WHERE name = 'network.request' GROUP BY 1, 2 ORDER BY 3 DESC"""),
        "v_searches" to ("Recherches : requête, résultats, délai" to """
            SELECT local, json_extract(props, '$.query') AS query, json_extract(props, '$.source') AS source,
              json_extract(props, '$.results') AS results, duration_ms, ok, message
            FROM events WHERE name = 'search.results' ORDER BY ts_ms DESC"""),
        "v_downloads" to ("Téléchargements : chaque changement d'état" to """
            SELECT local, download_id, json_extract(props, '$.title') AS title, json_extract(props, '$.status') AS status,
              json_extract(props, '$.step') AS step, duration_ms, json_extract(props, '$.size_bytes') AS size_bytes, message
            FROM events WHERE name = 'download.state' ORDER BY ts_ms DESC"""),
        "v_event_counts" to ("Combien d'événements de chaque type" to
            "SELECT category, name, COUNT(*) AS events, MAX(local) AS last_seen FROM events GROUP BY 1, 2 ORDER BY 3 DESC"),
        "v_energy" to ("Énergie sur batterie, par heure" to """
            SELECT substr(local, 1, 13) AS hour, player_state, window_state, COUNT(*) AS samples, ROUND(AVG(-power_mw)) AS battery_mw,
              MAX(battery_pct) - MIN(battery_pct) AS battery_points, ROUND(AVG(cpu_core_pct), 1) AS cpu_core_pct
            FROM samples WHERE on_battery = 1 GROUP BY 1, 2, 3 ORDER BY 1 DESC"""),
        "v_logs" to ("Lignes de journal (application, moteur audio)" to
            "SELECT local, source, level, logger, thread, message, stack, playback_id, session_id FROM logs ORDER BY ts_ms DESC"),
    )
}
