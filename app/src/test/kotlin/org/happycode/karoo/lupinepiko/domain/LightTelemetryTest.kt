package org.happycode.karoo.lupinepiko.domain

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe

class LightTelemetryTest : ShouldSpec({

    should("calculate estimated LED power in watts when battery voltage and LED current are known") {
        // given
        val activeTelemetry = LightTelemetry(
            model = LupineModel.PIKO_R_2019,
            hardwareRevision = 6,
            softwareRevision = 5,
            isLampOff = false,
            batteryVoltage = 8.1,
            ledCurrentAmps = 1.5,
            maxCurrentAmps = 3.0,
            consumedAh = 0.4,
            temperatureCelsius = 32.0,
        )
        val idleTelemetry = activeTelemetry.copy(isLampOff = true, ledCurrentAmps = 0.0)

        // when
        val activePower = activeTelemetry.estimatedPowerWatts
        val idlePower = idleTelemetry.estimatedPowerWatts

        // then
        activePower shouldBe (12.15 plusOrMinus 0.001)
        idlePower shouldBe (0.0 plusOrMinus 0.001)
    }

    should("expose valid temperature only when the decoded reading is not the invalid marker") {
        // given
        val telemetry = LightTelemetry(
            model = LupineModel.PIKO_R_2019,
            hardwareRevision = 6,
            softwareRevision = 5,
            isLampOff = false,
            batteryVoltage = 8.1,
            ledCurrentAmps = 1.5,
            maxCurrentAmps = 3.0,
            consumedAh = 0.4,
            temperatureCelsius = 32.0,
        )

        // when
        val valid = telemetry.validTemperatureCelsius
        val freezing = telemetry.copy(temperatureCelsius = 0.0).validTemperatureCelsius
        val invalid = telemetry.copy(temperatureCelsius = -1.0).validTemperatureCelsius

        // then
        valid shouldBe 32.0
        freezing shouldBe 0.0
        invalid shouldBe null
    }
})
