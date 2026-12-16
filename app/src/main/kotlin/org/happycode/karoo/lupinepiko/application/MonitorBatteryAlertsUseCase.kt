package org.happycode.karoo.lupinepiko.application

import org.happycode.karoo.lupinepiko.domain.BatteryAlertMonitor
import org.happycode.karoo.lupinepiko.domain.LightTelemetry

class MonitorBatteryAlertsUseCase(
    private val dispatcher: BatteryAlertDispatcher,
    private val monitor: BatteryAlertMonitor = BatteryAlertMonitor(),
) {
    operator fun invoke(telemetry: LightTelemetry) {
        monitor.evaluate(telemetry.batteryVoltage)?.let { level ->
            dispatcher.dispatch(level, telemetry.batteryVoltage)
        }
    }
}
