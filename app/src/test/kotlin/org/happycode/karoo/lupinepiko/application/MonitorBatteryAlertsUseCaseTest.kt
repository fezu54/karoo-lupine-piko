package org.happycode.karoo.lupinepiko.application

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import org.happycode.karoo.lupinepiko.domain.BatteryAlertLevel
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel

class MonitorBatteryAlertsUseCaseTest : ShouldSpec({

    fun telemetry(batteryVoltage: Double) = LightTelemetry(
        model = LupineModel.PIKO_R_2019,
        hardwareRevision = 6,
        softwareRevision = 5,
        isLampOff = false,
        batteryVoltage = batteryVoltage,
        ledCurrentAmps = 1.5,
        maxCurrentAmps = 3.0,
        consumedAh = 0.4,
        temperatureCelsius = 32.0,
    )

    should("dispatch battery alert with measured voltage when monitor confirms a threshold crossing") {
        // given
        val dispatched = mutableListOf<Pair<BatteryAlertLevel, Double>>()
        val monitorBatteryAlerts = MonitorBatteryAlertsUseCase(
            dispatcher = BatteryAlertDispatcher { level, voltage -> dispatched.add(level to voltage) },
        )

        // when
        listOf(7.2, 6.48, 6.48, 6.03, 6.03).forEach { monitorBatteryAlerts(telemetry(batteryVoltage = it)) }

        // then
        dispatched shouldBe listOf(
            BatteryAlertLevel.LOW to 6.48,
            BatteryAlertLevel.CRITICAL to 6.03,
        )
    }

    should("not dispatch anything when battery voltage stays healthy") {
        // given
        val dispatched = mutableListOf<Pair<BatteryAlertLevel, Double>>()
        val monitorBatteryAlerts = MonitorBatteryAlertsUseCase(
            dispatcher = BatteryAlertDispatcher { level, voltage -> dispatched.add(level to voltage) },
        )

        // when
        listOf(8.1, 7.8, 7.5).forEach { monitorBatteryAlerts(telemetry(batteryVoltage = it)) }

        // then
        dispatched shouldBe emptyList()
    }
})
