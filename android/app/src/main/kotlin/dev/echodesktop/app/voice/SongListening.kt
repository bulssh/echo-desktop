package dev.echodesktop.app.voice

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import dev.echodesktop.app.EchoApplication
import dev.echodesktop.app.platform.deviceAbis
import dev.echodesktop.app.platform.voiceModels
import dev.echodesktop.core.settings.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory

/**
 * The listening of songs on the phone, which finds when each word is sung. Off until the person turns it on: nothing is
 * downloaded, loaded nor computed before. It only works while Echo is on screen, and not on a low or hot phone.
 */
internal object SongListening {
    sealed interface State {
        data object Off : State
        data class Downloading(val part: Float) : State
        data object Failed : State
        data object On : State
    }

    private val log = LoggerFactory.getLogger(SongListening::class.java)
    private const val KEY = "lyrics_listening"
    private const val LOW_BATTERY = 20
    private const val CHECK_MS = 2_000L
    private const val PATIENCE_MS = 60_000L
    private const val NOT_LOOKED_AT = "not on screen"

    private val parts by lazy { ListeningParts(voiceModels(), deviceAbis().orEmpty()) }
    private val current = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = current
    private var job: Job? = null

    val isSupported: Boolean get() = parts.isSupported

    fun start(store: KeyValueStore) { if (store.getBoolean(KEY) == true && parts.isComplete) current.value = State.On }

    /** After the warning only. */
    fun turnOn(store: KeyValueStore, http: OkHttpClient, scope: CoroutineScope) {
        if (job?.isActive == true || current.value == State.On) return
        current.value = State.Downloading(0f)
        job = scope.launch(Dispatchers.IO) {
            try {
                // A cancelled download leaves nothing behind it (turnOff).
                parts.fetch(http, stopped = { !isActive }) { if (isActive) current.value = State.Downloading(it) }
                store.putBoolean(KEY, true)
                current.value = State.On
                log.info("Listening to songs is ready")
            } catch (e: Exception) {
                if (!isActive) return@launch
                log.warn("Cannot fetch what listens to songs", e)
                current.value = State.Failed
            }
        }
    }

    /** Gives the storage back too. */
    fun turnOff(store: KeyValueStore, scope: CoroutineScope) {
        val stopping = job
        stopping?.cancel()
        store.putBoolean(KEY, false)
        current.value = State.Off
        job = scope.launch(Dispatchers.IO) { stopping?.join(); parts.remove() }
    }

    /** Whether the phone may listen now; nothing at all while this is off. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val allowed: Flow<Boolean> = current.flatMapLatest { state ->
        if (state != State.On) emptyFlow() else flow {
            var good = false
            var lastSeen = 0L
            try {
                while (true) {
                    val reason = reasonAgainst(if (good) PowerManager.THERMAL_STATUS_SEVERE else PowerManager.THERMAL_STATUS_MODERATE)
                    val now = SystemClock.elapsedRealtime()
                    if (reason != NOT_LOOKED_AT) lastSeen = now
                    isPaused = good && reason == NOT_LOOKED_AT && now - lastSeen < PATIENCE_MS
                    good = reason == null || isPaused
                    why = reason.orEmpty()
                    emit(good)
                    delay(CHECK_MS)
                }
            } finally {
                isPaused = false
            }
        }.distinctUntilChanged().onEach { log.info(if (it) "Songs may be listened to" else "No listening for now: {}", why) }
    }

    private var why = ""

    /** A glance at another application only makes the listening wait: given up, it would start again from the beginning. */
    @Volatile var isPaused = false
        private set

    /** What has started is not given up either for a phone that is only warm: [hot] is then higher. */
    private fun reasonAgainst(hot: Int): String? {
        val app = EchoApplication.instance
        // With the music alone, Echo is a service: nobody looks at the lyrics.
        if (RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance > RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return NOT_LOOKED_AT
        val power = app.getSystemService(PowerManager::class.java)
        if (power.isPowerSaveMode) return "power saving"
        if (!power.isInteractive) return NOT_LOOKED_AT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && power.currentThermalStatus >= hot) return "hot phone"
        val battery = app.getSystemService(BatteryManager::class.java)
        return if (battery.isCharging || battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) >= LOW_BATTERY) null else "low battery"
    }

    /** ONNX Runtime finds by itself the library that is loaded here. */
    @Suppress("UnsafeDynamicallyLoadedCode")
    fun load() = System.load(parts.libraryFile.path)
}
