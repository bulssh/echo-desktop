package dev.echodesktop.telemetry

import dev.brahmkshatriya.echo.common.models.EchoMediaItem
import dev.echodesktop.core.telemetry.PlaybackProbe
import dev.echodesktop.core.telemetry.Telemetry
import dev.echodesktop.core.telemetry.TelemetryBackend
import dev.echodesktop.core.telemetry.TelemetryEnvironment
import dev.echodesktop.core.telemetry.TelemetryEvent
import dev.echodesktop.core.telemetry.TelemetryFactory
import dev.echodesktop.core.telemetry.TelemetrySettings
import dev.echodesktop.core.telemetry.TelemetrySources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Loaded by name from [Telemetry.install] when the build ships this module. */
class DevTelemetryFactory : TelemetryFactory {
    override fun create(environment: TelemetryEnvironment): TelemetryBackend = DevTelemetry(environment).apply { start() }
}

/**
 * The local recorder. Producers only append to a bounded queue; one
 * low-priority thread writes to SQLite and another one samples resources.
 */
internal class DevTelemetry(
    private val environment: TelemetryEnvironment,
    private val sampling: Boolean = true,
    flushMs: Long = 2_000,
) : TelemetryBackend {
    private val log = LoggerFactory.getLogger(DevTelemetry::class.java)
    val folder = File(environment.dataRoot, "dev-telemetry")
    private val configFile = File(folder, "config.json")
    val settings = MutableStateFlow(readSettings())

    val sessionId: String = Times.file(environment.launchedAtMs) + "-" + UUID.randomUUID().toString().take(6)
    private val startNanos = System.nanoTime()
    private val seq = AtomicLong()
    private val closed = AtomicBoolean()
    private val breadcrumbs = Breadcrumbs()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val debugFile = File(folder, "telemetry.db")
    val listeningFile = File(File(environment.dataRoot, "listening"), "listening.db")
    val recorder = Recorder(debugFile, listeningFile, flushMs, onOpened = ::opened)

    override val recording: Boolean get() = settings.value.journal
    override val tracing: Boolean get() = recording && settings.value.traceUntilMs > System.currentTimeMillis()
    override val console = DevConsole(this)

    @Volatile private var sources: TelemetrySources? = null
    @Volatile var online = true
        private set

    private val tracker = PlaybackTracker(
        speed = { sources?.speed?.invoke() ?: 1.0 },
        onChange = ::onPlayback,
        event = { name, record, props, error ->
            if (recording) {
                record(
                    TelemetryEvent(name).apply {
                        track(record.item.extensionId, record.track)
                        playbackId = record.playbackId
                        this.error = error
                        if (name == "playback.error") ok = false
                        critical = name == "playback.error" || name == "playback.ended"
                        props.forEach { (k, v) -> this[k] = v }
                    },
                )
            }
        },
    )
    override val playback: PlaybackProbe get() = if (settings.value.active) tracker else PlaybackProbe.None

    private val logs = LogCapture { line -> writeLog("app", line.atMs, line.level, line.logger, line.thread, line.message, line.stack, line.severe) }

    fun start() {
        resume()
        Runtime.getRuntime().addShutdownHook(Thread({ close("process exit") }, "telemetry-exit"))
    }

    private val lifecycle = Any()
    private var engineJob: kotlinx.coroutines.Job? = null
    @Volatile private var sampler: SamplerThread? = null

    /** Starts what the settings ask for and is not running yet. Switched off, nothing runs and no file is opened. */
    private fun resume() = synchronized(lifecycle) {
        val s = settings.value
        if (!s.active || closed.get()) return@synchronized
        if (s.journal && !recorder.isStarted) journalAtStart = true
        recorder.start()
        val state = sources?.engineState
        if (engineJob == null && state != null) engineJob = scope.launch { state.collect { tracker.engine(it) } }
        if (!s.journal) return@synchronized
        logs.install()
        if (sampling && sampler == null) sampler = SamplerThread().also { it.start() }
        if (ui == null) ui = startUiWatch?.invoke()
    }

    private fun stopJournal() {
        logs.uninstall()
        sampler?.also { sampler = null }?.interrupt()
        ui?.also { ui = null }?.interrupt()
    }

    // ---- Session ---------------------------------------------------------------------------------

    /** Runs on the writer thread, so opening the databases never delays the window. */
    @Suppress("UNUSED_PARAMETER")
    private fun opened(debug: Db, listening: Db) {
        if (journalAtStart) beginSession(debug)
    }

    /** Whether the journal was on when the databases started to open: it may be switched off before they are ready. */
    @Volatile private var journalAtStart = false

    /** Only used by the writer thread. */
    private var sessionOpened = false

    private fun beginSession(debug: Db) {
        sessionOpened = true
        val now = environment.launchedAtMs
        val installId = File(folder, "install-id").let { f ->
            f.takeIf { it.isFile }?.readText()?.trim()?.ifEmpty { null } ?: UUID.randomUUID().toString().also(f::writeText)
        }
        val previous = debug.connection.table("SELECT session_id, app_version, last_seen_ms, end_reason, pid FROM sessions ORDER BY started_ms DESC LIMIT 1")
        val number = debug.connection.table("SELECT COALESCE(MAX(launch_number), 0) + 1 AS n FROM sessions").rows[0][0]?.toInt() ?: 1
        val uptime = runCatching { com.sun.jna.platform.win32.Kernel32.INSTANCE.GetTickCount64() / 1000 }.getOrNull()
        val previousEnd = if (previous.rows.isEmpty()) null else previous.value(0, "end_reason")
        debug.run(
            """INSERT INTO sessions(session_id, install_id, launch_number, pid, started_ms, started_local, timezone, last_seen_ms, app_version,
              previous_version, launch_source, windows_uptime_s, machine, user_name, os, java) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            sessionId, installId, number, ProcessHandle.current().pid(), now, Times.local(now), java.time.ZoneId.systemDefault().id, now,
            environment.appVersion, previous.rows.firstOrNull()?.get(1), environment.launchSource, uptime, Machine.name,
            System.getProperty("user.name"), "${System.getProperty("os.name")} ${System.getProperty("os.version")}", System.getProperty("java.version"),
        )
        record(
            TelemetryEvent("app.start", now).apply {
                critical = true
                this["launch_number"] = number
                this["source"] = environment.launchSource
                this["arguments"] = environment.arguments
                this["windows_uptime_s"] = uptime
                this["previous_version"] = previous.rows.firstOrNull()?.get(1)
                this["previous_end"] = previousEnd
            },
        )
        if (previous.rows.isNotEmpty() && previousEnd == null) reportUncleanEnd(debug, previous.rows[0][0].orEmpty(), previous.rows[0][2], previous.rows[0][4])
        saveDetails("machine", Machine.facts())
        details.forEach { (kind, values) -> saveDetails(kind, values) }
        saveDetails("telemetry", mapOf("settings" to settings.value.toString(), "arguments" to environment.arguments))
        purge(debug)
    }

    private fun reportUncleanEnd(db: Db, previousId: String, lastSeen: String?, pid: String?) {
        db.run("UPDATE sessions SET end_reason='unclean', ended_ms=last_seen_ms WHERE session_id=?", previousId)
        db.run("UPDATE playbacks SET end_reason='interrupted' WHERE session_id=? AND end_reason IS NULL", previousId)
        val lastEvents = db.connection.table("SELECT local, name, message FROM events WHERE session_id=? ORDER BY seq DESC LIMIT 25", previousId)
        // The JVM writes hs_err_pid<pid>.log in its working directory when native code crashes.
        val crash = listOfNotNull(System.getProperty("user.dir"), System.getProperty("java.io.tmpdir"), System.getProperty("user.home"))
            .map { File(it, "hs_err_pid$pid.log") }.firstOrNull { it.isFile }
        record(
            TelemetryEvent("app.unclean_end").apply {
                critical = true
                ok = false
                this["previous_session"] = previousId
                this["last_seen"] = lastSeen?.toLongOrNull()?.let(Times::local)
                this["last_events"] = lastEvents.rows.map { it.filterNotNull().joinToString(" ") }
                this["crash_file"] = crash?.path
            },
        )
        crash?.let { snapshot("native crash of the previous session", it.readText().take(MAX_SNAPSHOT)) }
    }

    /** Kept for a recorder switched on later. */
    private val details = java.util.concurrent.ConcurrentHashMap<String, Map<String, Any?>>()

    override fun sessionDetails(kind: String, values: Map<String, Any?>) {
        details[kind] = values
        if (recording) saveDetails(kind, values)
    }

    private fun saveDetails(kind: String, values: Map<String, Any?>) {
        val now = System.currentTimeMillis()
        recorder.write(Target.Debug, critical = true) { db ->
            db.run("INSERT OR REPLACE INTO session_details VALUES(?,?,?,?)", sessionId, kind, now, jsonOf(values) ?: "{}")
        }
    }

    override fun close(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        tracker.stopped("app_closed")
        settingChanges.flushAll()
        if (recording) {
            record(
                TelemetryEvent("app.close").apply {
                    critical = true
                    this["reason"] = reason
                    this["minutes"] = (System.currentTimeMillis() - environment.launchedAtMs) / 60_000
                    this["events"] = seq.get()
                    this["dropped"] = recorder.dropped.get()
                },
            )
            saveSession(reason)
        }
        scope.cancel()
        logs.uninstall()
        recorder.close()
    }

    private fun saveSession(endReason: String?) {
        val now = System.currentTimeMillis()
        val written = recorder.written.get()
        val dropped = recorder.dropped.get()
        val cpu = Math.round(cpuShare() * 10_000) / 100.0
        val times = windowTimes.snapshot()
        recorder.write(Target.Debug, critical = endReason != null) { db ->
            db.run(
                """UPDATE sessions SET last_seen_ms=?, ended_ms=CASE WHEN ? IS NULL THEN ended_ms ELSE ? END, end_reason=COALESCE(?, end_reason),
                  foreground_ms=?, background_ms=?, hidden_ms=?, events_written=?, events_dropped=?, tracer_cpu_pct=?, tracer_write_ms_max=? WHERE session_id=?""",
                now, endReason, now, endReason, times["foreground"] ?: 0, times["background"] ?: 0, (times["hidden"] ?: 0) + (times["minimized"] ?: 0),
                written, dropped, cpu, recorder.maxWriteMs, sessionId,
            )
        }
    }

    // ---- Events ----------------------------------------------------------------------------------

    private val settingChanges = Coalescer { record(it) }

    override fun record(event: TelemetryEvent) {
        if (event.name == "settings.changed" && settingChanges.offer(event)) return
        if (event.name == "settings.changed" && Redactor.isSecretKey(event.props["setting"].toString())) {
            listOf("old", "new").forEach { k -> event.props.computeIfPresent(k) { _, _ -> Redactor.MASK } }
        }
        val state = Telemetry.state
        // Recorded once the databases are open, after events of the same millisecond: it still comes first.
        val n = if (event.name == "app.start") 0 else seq.incrementAndGet()
        val screen = state.screen
        val window = state.window
        if (event.name == "app.window") windowTimes.enter(event.props["to"].toString())
        val playing = tracker.record
        val playbackId = event.playbackId ?: playing?.playbackId
        val severity = if (event.error != null || event.name.startsWith("error.") || event.name == "ui.freeze") "error" else if (event.ok == false) "warning" else "info"
        if (event.name.startsWith("error.")) event["breadcrumbs"] = breadcrumbs.last(CRUMBS_ON_ERROR)
        breadcrumbs.add(event)
        val experiment = settings.value.experiment.ifEmpty { null }
        recorder.write(Target.Debug, event.critical || severity == "error") { db ->
            val stack = event.error?.let { Redactor.text(it.stackTraceToString()) }
            db.run(
                """INSERT INTO events(session_id, seq, ts_ms, utc, local, mono_ms, category, name, version, severity, origin, screen, window_state,
                  player_state, position_ms, playback_id, track_uid, request_id, ui_action_id, queue_op_id, download_id, extension_op_id, experiment_id,
                  ok, duration_ms, thread, message, error_type, stack, props) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                sessionId, n, event.atMs, Times.utc(event.atMs), Times.local(event.atMs), (event.atNanos - startNanos) / 1_000_000,
                event.name.substringBefore('.'), event.name, EventCatalog.byName[event.name]?.version ?: 0, severity, event.origin, screen, window,
                playing?.state, playing?.positionMs, playbackId, event.trackUid ?: playing?.trackUid, event.requestId, event.uiActionId, event.queueOpId,
                event.downloadId, event.extensionOpId, experiment, event.ok, event.durationMs, event.thread,
                (event.message ?: event.error?.message)?.let(Redactor::text), event.error?.javaClass?.name, stack, jsonOf(event.props),
            )
            if (event.name == "app.startup_step") {
                when (event.props["step"]) {
                    "first_frame" -> db.run("UPDATE sessions SET first_frame_ms=? WHERE session_id=?", event.durationMs, sessionId)
                    "ready" -> db.run("UPDATE sessions SET ready_ms=? WHERE session_id=?", event.durationMs, sessionId)
                }
            }
        }
    }

    override fun preference(kind: String, value: Boolean, extensionId: String, item: EchoMediaItem) {
        val now = System.currentTimeMillis()
        if (recording) {
            record(
                TelemetryEvent("preference.set").apply {
                    this["kind"] = kind; this["value"] = value; this["item_type"] = item::class.simpleName
                    this["item_id"] = item.id; this["title"] = item.title; this["source"] = extensionId
                },
            )
        }
        if (settings.value.registry) recorder.write(Target.Listening) { ListeningRegistry.savePreference(it, kind, value, extensionId, item, now) }
    }

    override fun log(source: String, level: String, logger: String, message: String) =
        writeLog(source, System.currentTimeMillis(), level.uppercase(), logger, Thread.currentThread().name, message, null, severe = level == "error" || level == "fatal")

    fun writeLog(source: String, atMs: Long, level: String, logger: String?, thread: String?, message: String, stack: String?, severe: Boolean) {
        if (!recording) return
        val playbackId = tracker.playbackId
        recorder.write(Target.Debug, severe) { db ->
            db.run("INSERT INTO logs(session_id, ts_ms, local, source, level, logger, thread, playback_id, message, stack) VALUES(?,?,?,?,?,?,?,?,?,?)",
                sessionId, atMs, Times.local(atMs), source, level, logger, thread, playbackId, Redactor.text(message), stack?.let(Redactor::text))
        }
    }

    // ---- Playback --------------------------------------------------------------------------------

    private var listeningSavedAt = 0L

    private fun onPlayback(r: PlaybackRecord, change: PlaybackTracker.Change) {
        val now = System.currentTimeMillis()
        val volume = sources?.volume?.invoke()
        val speed = sources?.speed?.invoke()
        if (settings.value.registry) {
            val track = r.track
            if (change == PlaybackTracker.Change.Started || change == PlaybackTracker.Change.Track) {
                recorder.write(Target.Listening) { ListeningRegistry.saveTrack(it, r.item.extensionId, track, now) }
            }
            // A track that never made a sound is not a listening.
            val due = change == PlaybackTracker.Change.Ended || now - listeningSavedAt > LISTENING_SAVE_MS
            if (r.firstSoundMs != null && due) {
                listeningSavedAt = now
                val online = online
                recorder.write(Target.Listening) { ListeningRegistry.saveListen(it, r, Machine.name, environment.appVersion, sessionId, online) }
            }
        }
        if (!recording) return
        recorder.write(Target.Debug, change == PlaybackTracker.Change.Ended) { db ->
            db.run(
                """INSERT OR REPLACE INTO playbacks(playback_id, session_id, track_uid, started_ms, local, title, artists, album, source, mode, start_reason,
                  origin, end_reason, state, duration_ms, start_position_ms, end_position_ms, listened_ms, listened_pct, paused_ms, buffering_ms, stalled_ms,
                  stalls, pauses, seeks, resolve_ms, first_sound_ms, retries, errors, last_error, codec, bitrate_kbps, sample_rate_hz, quality, volume, speed,
                  app_version) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                r.playbackId, sessionId, r.trackUid, r.startedMs, Times.local(r.startedMs), r.track.title, r.track.artists.joinToString("; ") { it.name },
                r.track.album?.title, r.item.extensionId, r.mode, r.reason, r.origin, r.endReason, r.state, r.durationMs, r.startPositionMs, r.positionMs,
                r.listenedMs, r.listenedPct?.let { Math.round(it * 10) / 10.0 }, r.pausedNanos / 1_000_000, r.bufferingNanos / 1_000_000,
                r.stalledNanos / 1_000_000, r.stalls, r.pauses, r.seeks, r.resolveMs, r.firstSoundMs, r.retries, r.errors, r.lastError?.let(Redactor::text),
                r.codec, r.bitrateBps?.div(1000), r.sampleRateHz, r.quality, volume, speed, environment.appVersion,
            )
        }
    }

    override fun attach(sources: TelemetrySources) {
        this.sources = sources
        resume()
    }

    private fun heartbeat() {
        val record = tracker.record ?: return
        if (record.state == "ended") return
        tracker.tick()
        val from = sources ?: return
        val now = System.currentTimeMillis()
        val state = record.state
        val position = record.positionMs
        val buffered = from.engineState?.value?.bufferedMs
        val rate = runCatching { from.engineRate() }.getOrNull()
        val properties = runCatching { from.engineProperties() }.getOrDefault(emptyMap())
        val volume = from.volume()
        val window = Telemetry.state.window
        recorder.write(Target.Debug) { db ->
            db.run("INSERT INTO heartbeats VALUES(?,?,?,?,?,?,?,?,?,?)", record.playbackId, sessionId, now, state, position, buffered,
                rate?.let { it / 1024.0 }, volume, window, jsonOf(properties))
        }
    }

    // ---- Samples ---------------------------------------------------------------------------------

    private val windowTimes = WindowTimes()
    @Volatile private var samplerCpu = 0L

    /** CPU of the two recorder threads since the start, as a share of one core. */
    fun cpuShare(): Double = (recorder.cpuNanos() + samplerCpu).toDouble() / (System.nanoTime() - startNanos).coerceAtLeast(1)

    private inner class SamplerThread : Thread("telemetry-sampler") {
        private val sampler by lazy { Sampler(environment.dataRoot) }
        private val recent = ArrayDeque<String>()
        private var heartbeatAt = 0L
        private var threadsAt = 0L
        private var slowAt = 0L
        private var sessionAt = 0L
        private var purgeAt = System.nanoTime()
        private var droppedSeen = 0L
        private var lastPower: Any? = null
        private var lastScreens: Any? = null
        private val snapshotAt = HashMap<String, Long>()
        private var hotSamples = 0
        private val bean = java.lang.management.ManagementFactory.getThreadMXBean()

        init {
            isDaemon = true
            priority = NORM_PRIORITY - 1
        }

        override fun run() {
            // The start-up has priority over its measurement; the steps are recorded as events.
            try {
                sleep(START_DELAY_MS)
            } catch (_: InterruptedException) {
                return
            }
            var previous = System.currentTimeMillis()
            while (!closed.get() && this@DevTelemetry.sampler === this) {
                val s = settings.value
                val visible = Telemetry.state.window == "foreground" || Telemetry.state.window == "background"
                val period = if (tracing) minOf(s.sampleMs, TRACE_SAMPLE_MS) else if (visible) s.sampleMs else s.hiddenSampleMs
                val now = System.currentTimeMillis()
                if (now - previous > period + SLEEP_GAP_MS) {
                    Telemetry.event("system.sleep") { this["gap_ms"] = now - previous }
                }
                previous = now
                if (s.journal) runCatching { turn(period) }.onFailure { log.debug("Sample skipped", it) }
                samplerCpu = runCatching { bean.currentThreadCpuTime }.getOrDefault(0L)
                try {
                    sleep(period)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }

        private fun every(last: Long, ms: Long) = System.nanoTime() - last >= ms * 1_000_000

        private fun turn(period: Long) {
            val sample = sampler.sample(sources, recorder.cpuNanos() + samplerCpu, ui?.lastLatencyMs)
            save(sample, period)
            val now = System.nanoTime()
            if (every(heartbeatAt, if (tracing) TRACE_SAMPLE_MS else settings.value.heartbeatMs)) {
                heartbeatAt = now
                heartbeat()
            }
            if (every(threadsAt, if (tracing) TRACE_THREADS_MS else THREADS_MS)) {
                threadsAt = now
                val busiest = sampler.busiestThreads()
                val at = System.currentTimeMillis()
                recorder.write(Target.Debug) { db -> busiest.forEach { (name, pct) -> db.run("INSERT INTO thread_samples VALUES(?,?,?,?)", sessionId, at, name, pct) } }
            }
            if (every(slowAt, SLOW_MS)) {
                slowAt = now
                watchSystem(sample)
            }
            if (every(sessionAt, SESSION_MS)) {
                sessionAt = now
                saveSession(null)
                val dropped = recorder.dropped.get()
                if (dropped > droppedSeen) {
                    record(TelemetryEvent("tracer.overload").apply { this["dropped"] = dropped - droppedSeen; critical = true })
                    droppedSeen = dropped
                }
            }
            if (every(purgeAt, PURGE_MS)) {
                purgeAt = now
                recorder.write(Target.Debug) { purge(it) }
            }
            thresholds(sample)
        }

        private fun save(sample: Sample, period: Long) {
            val now = System.currentTimeMillis()
            val playing = tracker.record
            val values = LinkedHashMap<String, Any?>()
            values["session_id"] = sessionId
            values["ts_ms"] = now
            values["local"] = Times.local(now)
            values["elapsed_s"] = (now - environment.launchedAtMs) / 1000.0
            values["period_ms"] = period
            values["window_state"] = Telemetry.state.window
            values["screen"] = Telemetry.state.screen
            values["features"] = Telemetry.state.features.joinToString("+").ifEmpty { null }
            values["player_state"] = playing?.state ?: "stopped"
            values["playback_id"] = playing?.playbackId
            values.putAll(sample.values)
            values["tracer_queue"] = recorder.queued
            recent += "${values["local"]} cpu=${values["cpu_core_pct"]}% ram=${values["ram_mb"]}MB heap=${values["heap_used_mb"]}MB fps=${values["fps"]} frame_max=${values["frame_max_ms"]}ms"
            if (recent.size > RECENT) recent.removeFirst()
            val sql = insertSample ?: "INSERT INTO samples(${values.keys.joinToString()}) VALUES(${values.keys.joinToString { "?" }})".also { insertSample = it }
            recorder.write(Target.Debug) { db -> db.runAll(sql, values.values.toList()) }
        }

        private var insertSample: String? = null

        private fun watchSystem(sample: Sample) {
            val power = sample.values["on_battery"]
            if (power != null && power != lastPower) {
                Telemetry.event("system.power") {
                    this["on_battery"] = power; this["battery_pct"] = sample.values["battery_pct"]; this["windows_saver"] = sample.values["windows_saver"]
                }
                lastPower = power
            }
            val screens = Machine.screens()
            if (screens != lastScreens) {
                Telemetry.event("system.screens") { this["screens"] = screens }
                lastScreens = screens
            }
            val up = runCatching {
                java.net.NetworkInterface.networkInterfaces().filter { it.isUp && !it.isLoopback && !it.isVirtual && it.inetAddresses().findAny().isPresent }
                    .map { it.displayName }.toList()
            }.getOrDefault(emptyList())
            if (up.isNotEmpty() != online) {
                online = up.isNotEmpty()
                Telemetry.event("system.network") { this["online"] = online; this["interfaces"] = up }
            }
        }

        /** Keeps the state of the process when something looks wrong, at most once per reason every few minutes. */
        private fun thresholds(sample: Sample) {
            val cpu = sample.number("cpu_core_pct") ?: 0.0
            hotSamples = if (cpu > HOT_CPU_PCT) hotSamples + 1 else 0
            when {
                hotSamples == HOT_SAMPLES -> capture("cpu above $HOT_CPU_PCT % of one core")
                (sample.number("ram_mb") ?: 0.0) > HIGH_RAM_MB -> capture("memory above $HIGH_RAM_MB MB")
                (sample.number("frame_max_ms") ?: 0.0) > SLOW_FRAME_MS -> capture("frame above $SLOW_FRAME_MS ms")
            }
        }

        private fun capture(reason: String) {
            if (snapshotAt[reason]?.let { !every(it, SNAPSHOT_GAP_MS) } == true) return
            snapshotAt[reason] = System.nanoTime()
            snapshot(reason, "Recent samples\n" + recent.joinToString("\n") + "\n\nThreads\n" + sampler.threadDump())
        }
    }

    /** Free text attached to the session: thread dumps, crash files. */
    fun snapshot(reason: String, content: String) {
        val now = System.currentTimeMillis()
        val state = "screen=${Telemetry.state.screen} window=${Telemetry.state.window} features=${Telemetry.state.features}\n\nLast events\n" +
            breadcrumbs.last(CRUMBS_ON_ERROR).joinToString("\n") + "\n\n"
        val playbackId = tracker.playbackId
        recorder.write(Target.Debug, critical = true) { db ->
            db.run("INSERT INTO snapshots(session_id, ts_ms, local, reason, playback_id, content) VALUES(?,?,?,?,?,?)",
                sessionId, now, Times.local(now), reason, playbackId, Redactor.text(state) + content.take(MAX_SNAPSHOT))
        }
    }

    @Volatile private var ui: UiWatch? = null

    override fun watchUi(thread: Thread, post: (Runnable) -> Unit) {
        if (startUiWatch != null || !sampling) return
        startUiWatch = { newUiWatch(thread, post) }
        resume()
    }

    private var startUiWatch: (() -> UiWatch)? = null

    private fun newUiWatch(thread: Thread, post: (Runnable) -> Unit) =
        UiWatch(thread, post, active = { recording && Telemetry.state.window.let { it == "foreground" || it == "background" } }, isClosed = closed::get) { ms, stack ->
            record(
                TelemetryEvent("ui.freeze").apply {
                    critical = true
                    durationMs = ms
                    this["stack"] = stack
                },
            )
        }.also { it.start() }

    // ---- Settings and retention ------------------------------------------------------------------

    fun update(next: TelemetrySettings): Unit = synchronized(lifecycle) {
        val clean = next.clamped()
        val before = settings.value
        if (clean == before) return@synchronized
        fun note() = record(
            TelemetryEvent("tracer.settings").apply {
                critical = true
                this["enabled"] = clean.enabled; this["recording"] = clean.recording; this["listening"] = clean.listening
                this["trace"] = clean.traceUntilMs > System.currentTimeMillis(); this["sample_ms"] = clean.sampleMs; this["experiment"] = clean.experiment
            },
        )
        if (before.journal) note()
        if (before.active && !clean.active) {
            // The listening so far is kept; the rest of the track is not recorded.
            tracker.stopped("telemetry_off")
            engineJob?.cancel()
            engineJob = null
        }
        if (before.journal && !clean.journal) {
            settingChanges.flushAll()
            saveSession("telemetry_off")
            stopJournal()
        }
        settings.value = clean
        resume()
        if (!before.journal && clean.journal) {
            recorder.write(Target.Debug, critical = true) { db ->
                if (sessionOpened) db.run("UPDATE sessions SET end_reason=NULL, ended_ms=NULL WHERE session_id=?", sessionId) else beginSession(db)
            }
            note()
        }
        runCatching {
            folder.mkdirs()
            dev.echodesktop.core.util.AtomicFiles.write(configFile, json.encodeToString(TelemetrySettings.serializer(), clean).encodeToByteArray())
        }.onFailure { log.warn("Cannot save the telemetry settings", it) }
    }

    private fun readSettings(): TelemetrySettings = runCatching {
        if (configFile.isFile) json.decodeFromString(TelemetrySettings.serializer(), configFile.readText()).clamped() else TelemetrySettings()
    }.getOrDefault(TelemetrySettings())

    /** Removes what is older than the retention, then the oldest days while the file is too large. */
    fun purge(db: Db) {
        val s = settings.value
        val now = System.currentTimeMillis()
        deleteBefore(db, now - s.retentionDays * DAY_MS)
        var days = s.retentionDays
        while (usedBytes(db) > s.maxSizeMb * 1_048_576L && days > 1) {
            days = (days / 2).coerceAtLeast(1)
            deleteBefore(db, now - days * DAY_MS)
        }
        // Outside a transaction only (at the start of the session); otherwise the space is reused.
        if (db.connection.autoCommit) db.connection.createStatement().use { it.execute("PRAGMA incremental_vacuum") }
    }

    private fun deleteBefore(db: Db, limit: Long) {
        DebugSchema.timed.forEach { db.run("DELETE FROM $it WHERE ts_ms < ?", limit) }
        db.run("DELETE FROM playbacks WHERE started_ms < ?", limit)
        db.run("DELETE FROM session_details WHERE session_id IN (SELECT session_id FROM sessions WHERE COALESCE(last_seen_ms, started_ms) < ?)", limit)
        db.run("DELETE FROM sessions WHERE COALESCE(last_seen_ms, started_ms) < ?", limit)
    }

    private fun usedBytes(db: Db): Long = db.connection.table(
        "SELECT (p.page_count - f.freelist_count) * s.page_size FROM pragma_page_count p, pragma_freelist_count f, pragma_page_size s",
    ).rows[0][0]?.toLongOrNull() ?: 0

    private companion object {
        val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
        const val DAY_MS = 86_400_000L
        const val LISTENING_SAVE_MS = 15_000L
        const val START_DELAY_MS = 1_500L
        const val SLEEP_GAP_MS = 20_000L
        const val TRACE_SAMPLE_MS = 500L
        const val THREADS_MS = 10_000L
        const val TRACE_THREADS_MS = 2_000L
        const val SLOW_MS = 30_000L
        const val SESSION_MS = 15_000L
        const val PURGE_MS = 3_600_000L
        const val SNAPSHOT_GAP_MS = 300_000L
        const val HOT_CPU_PCT = 90.0
        const val HOT_SAMPLES = 10
        const val HIGH_RAM_MB = 1_500.0
        const val SLOW_FRAME_MS = 400.0
        const val RECENT = 30
        const val CRUMBS_ON_ERROR = 25
        const val MAX_SNAPSHOT = 400_000
    }
}
