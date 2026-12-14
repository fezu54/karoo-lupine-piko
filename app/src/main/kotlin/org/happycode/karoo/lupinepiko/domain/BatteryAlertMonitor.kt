package org.happycode.karoo.lupinepiko.domain

class BatteryAlertMonitor(
    private val lowThresholdVolts: Double = DEFAULT_LOW_THRESHOLD_VOLTS,
    private val criticalThresholdVolts: Double = DEFAULT_CRITICAL_THRESHOLD_VOLTS,
    private val hysteresisVolts: Double = DEFAULT_HYSTERESIS_VOLTS,
) {
    private var lowAlertArmed = true
    private var criticalAlertArmed = true

    fun evaluate(voltage: Double): BatteryAlertLevel? {
        if (voltage <= 0.0) return null
        rearmIfRecovered(voltage)

        return when {
            voltage <= criticalThresholdVolts -> triggerCriticalIfArmed()
            voltage <= lowThresholdVolts -> triggerLowIfArmed()
            else -> null
        }
    }

    fun reset() {
        lowAlertArmed = true
        criticalAlertArmed = true
    }

    private fun rearmIfRecovered(voltage: Double) {
        if (!lowAlertArmed && voltage + VOLTAGE_EPSILON >= lowThresholdVolts + hysteresisVolts) {
            lowAlertArmed = true
        }
        if (!criticalAlertArmed && voltage + VOLTAGE_EPSILON >= criticalThresholdVolts + hysteresisVolts) {
            criticalAlertArmed = true
        }
    }

    private fun triggerCriticalIfArmed(): BatteryAlertLevel? =
        if (criticalAlertArmed) {
            criticalAlertArmed = false
            lowAlertArmed = false
            BatteryAlertLevel.CRITICAL
        } else {
            null
        }

    private fun triggerLowIfArmed(): BatteryAlertLevel? =
        if (lowAlertArmed) {
            lowAlertArmed = false
            BatteryAlertLevel.LOW
        } else {
            null
        }

    companion object {
        const val DEFAULT_LOW_THRESHOLD_VOLTS = 6.5
        const val DEFAULT_CRITICAL_THRESHOLD_VOLTS = 6.1
        const val DEFAULT_HYSTERESIS_VOLTS = 0.3
        private const val VOLTAGE_EPSILON = 1e-9
    }
}
