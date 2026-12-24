package dev.echodesktop.app.energy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.echodesktop.core.energy.EnergyDecision
import dev.echodesktop.core.energy.EnergyReason
import dev.echodesktop.core.energy.EnergySetting
import dev.echodesktop.core.energy.decideEnergy
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.platformwindows.PowerStatus
import dev.echodesktop.platformwindows.WindowsResources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory

/**
 * Energy saver ("eco" badge in the top bar). While [active]:
 * - (only with -Decho.perf.ecoQos=true) Windows efficiency mode (EcoQoS), which measured worse;
 * - the sidebar vinyl and the taskbar icon stop turning;
 * - the waveform visualizer and loading indicators draw 10 and 15 times a second instead of 30;
 * - page transitions are skipped;
 * - the audio engine reports the position every 0.5 s and the buffered time every 5 s, so the
 *   progress bar repaints less often;
 * - the resource monitor samples every 5 s instead of 2 s.
 * Nothing else changes: audio quality, features and the look of every screen stay the same.
 */
object EnergySaver {
    private val log = LoggerFactory.getLogger(EnergySaver::class.java)

    /** Observed by Compose. */
    var decision by mutableStateOf(EnergyDecision(false, EnergyReason.Disabled))
        private set
    val active: Boolean get() = decision.active

    /** Last power status read from Windows (null elsewhere). */
    var power by mutableStateOf<PowerStatus?>(null)
        private set

    /** True when Windows accepted the efficiency mode request. */
    var efficiencyMode by mutableStateOf(false)
        private set

    /** Creates the states above, by loading this object. */
    fun prepare() = Unit

    /** Frame interval of a decorative animation running every [normalMs] outside eco mode. */
    fun frameMs(normalMs: Long, ecoFactor: Int = 3): Long = if (active) normalMs * ecoFactor else normalMs

    fun setting(store: KeyValueStore): EnergySetting = EnergySetting.from(store.getString(EnergySetting.SETTINGS_KEY))

    /**
     * Follows the setting and, in automatic mode, the power source (read every 20 s: one
     * GetSystemPowerStatus call). Applies changes at once; idle otherwise (no polling).
     */
    fun start(store: KeyValueStore, scope: CoroutineScope, onChange: (Boolean) -> Unit = {}) {
        listener = onChange
        scope.launch(Dispatchers.Default) {
            power = runCatching { WindowsResources.powerStatus() }.getOrNull()
            while (true) {
                val version = store.changes.value
                val setting = setting(store)
                if (setting == EnergySetting.Auto) power = runCatching { WindowsResources.powerStatus() }.getOrNull()
                apply(decideEnergy(setting, power?.onBattery, power?.windowsSaverOn))
                // Sleeps until the settings change; in automatic mode, also re-reads the power source.
                val timeout = if (setting == EnergySetting.Auto) POWER_PERIOD_MS else Long.MAX_VALUE
                withTimeoutOrNull(timeout) { store.changes.first { it != version } }
            }
        }
    }

    private fun apply(next: EnergyDecision) {
        val changed = next.active != decision.active || !initialised
        if (!changed && next == decision) return
        decision = next
        if (changed) {
            initialised = true
            val useEcoQos = dev.echodesktop.app.ui.components.PerfFlags.ecoQos
            efficiencyMode = next.active && useEcoQos && runCatching { WindowsResources.setEfficiencyMode(true) }.getOrDefault(false)
            if (!next.active && useEcoQos) runCatching { WindowsResources.setEfficiencyMode(false) }
            runCatching { listener(next.active) }.onFailure { log.warn("Energy saver listener failed", it) }
            log.info("Energy saver: {} ({}); Windows efficiency mode: {}; power: {}",
                if (next.active) "on" else "off", next.reason, efficiencyMode, power)
        }
    }

    private var initialised = false
    private var listener: (Boolean) -> Unit = {}
    private const val POWER_PERIOD_MS = 20_000L
}
