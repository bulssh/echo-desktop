package dev.echodesktop.core.energy

/** The energy saver setting chosen in Settings. */
enum class EnergySetting(val key: String) {
    Off("off"),
    On("on"),
    /** On while the computer runs on battery or Windows' own energy saver is on. */
    Auto("auto");

    companion object {
        const val SETTINGS_KEY = "energy_saver"

        fun from(key: String?): EnergySetting = entries.firstOrNull { it.key == key } ?: Off
    }
}

/** Why the energy saver is on or off right now (shown in the monitor and written to the log). */
enum class EnergyReason { Disabled, Forced, OnBattery, WindowsSaver, OnMains }

data class EnergyDecision(val active: Boolean, val reason: EnergyReason)

/** [onBattery] and [windowsSaver] are null when Windows does not say (desktop PC, other system). */
fun decideEnergy(setting: EnergySetting, onBattery: Boolean?, windowsSaver: Boolean?): EnergyDecision = when (setting) {
    EnergySetting.Off -> EnergyDecision(false, EnergyReason.Disabled)
    EnergySetting.On -> EnergyDecision(true, EnergyReason.Forced)
    EnergySetting.Auto -> when {
        windowsSaver == true -> EnergyDecision(true, EnergyReason.WindowsSaver)
        onBattery == true -> EnergyDecision(true, EnergyReason.OnBattery)
        else -> EnergyDecision(false, EnergyReason.OnMains)
    }
}
