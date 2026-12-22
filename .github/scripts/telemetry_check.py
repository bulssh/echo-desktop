"""Checks the telemetry journal written by the smoke test (its process was killed on purpose) and prints its cost."""
import sqlite3
import sys

db = sqlite3.connect(sys.argv[1])


def show(title, sql):
    cursor = db.execute(sql)
    rows = cursor.fetchall()
    print(f"\n{title}\n" + " | ".join(c[0] for c in cursor.description))
    for row in rows:
        print(" | ".join("" if v is None else str(v) for v in row))
    return rows


sessions = show("Sessions", "SELECT app_version, launch_source, end_reason, first_frame_ms, ready_ms, events_written, events_dropped, tracer_cpu_pct, tracer_write_ms_max FROM sessions")
show("Start-up", "SELECT step, ms FROM v_startup")
show("Events", "SELECT * FROM v_event_counts")
show("Cost", "SELECT screen, window_state, samples, cpu_core_pct, ram_mb, fps, frame_p95_ms FROM v_cost_by_screen")
show("Threads", "SELECT thread, samples, cpu_core_pct, max_pct FROM v_threads LIMIT 15")
show("Recorder", "SELECT ROUND(AVG(tracer_cpu_pct), 3) AS avg_pct, MAX(tracer_cpu_pct) AS max_pct, MAX(tracer_queue) AS queue, COUNT(*) AS samples FROM samples")
show("Problems", "SELECT name, severity, message FROM events WHERE severity <> 'info'")

samples = db.execute("SELECT COUNT(*) FROM samples").fetchone()[0]
integrity = db.execute("PRAGMA quick_check").fetchone()[0]
if len(sessions) != 1 or sessions[0][3] is None or samples < 5 or integrity != "ok":
    sys.exit(f"unexpected journal: {len(sessions)} sessions, {samples} samples, integrity {integrity}")
