package org.happycode.karoo.lupinepiko.domain

class BatteryAlertMonitor(
    private val lowThresholdVolts: Double = DEFAULT_LOW_THRESHOLD_VOLTS,
    private val criticalThresholdVolts: Double = DEFAULT_CRITICAL_THRESHOLD_VOLTS,
    private val hysteresisVolts: Double = DEFAULT_HYSTERESIS_VOLTS,
    private val requiredConsecutiveReadings: Int = DEFAULT_REQUIRED_CONSECUTIVE_READINGS,
) {
    init {
        require(requiredConsecutiveReadings >= 1) { "requiredConsecutiveReadings must be at least 1" }
    }

    private var lowAlertArmed = true
    private var criticalAlertArmed = true
    private var consecutiveLowReadings = 0
    private var consecutiveCriticalReadings = 0

    fun evaluate(voltage: Double): BatteryAlertLevel? {
        if (voltage <= 0.0) return null
        rearmIfRecovered(voltage)
        updateConsecutiveCounts(voltage)

        return when {
            consecutiveCriticalReadings >= requiredConsecutiveReadings -> triggerCriticalIfArmed()
            consecutiveLowReadings >= requiredConsecutiveReadings -> triggerLowIfArmed()
            else -> null
        }
    }

    private fun rearmIfRecovered(voltage: Double) {
        if (!lowAlertArmed && voltage + VOLTAGE_EPSILON >= lowThresholdVolts + hysteresisVolts) {
            lowAlertArmed = true
        }
        if (!criticalAlertArmed && voltage + VOLTAGE_EPSILON >= criticalThresholdVolts + hysteresisVolts) {
            criticalAlertArmed = true
        }
    }

    private fun updateConsecutiveCounts(voltage: Double) {
        consecutiveCriticalReadings = if (voltage <= criticalThresholdVolts) consecutiveCriticalReadings + 1 else 0
        consecutiveLowReadings = if (voltage <= lowThresholdVolts) consecutiveLowReadings + 1 else 0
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
        const val DEFAULT_REQUIRED_CONSECUTIVE_READINGS = 2
        private const val VOLTAGE_EPSILON = 1e-9
    }
}
