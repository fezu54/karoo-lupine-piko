package org.happycode.karoo.lupinepiko.domain

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe

class LightTelemetryTest : ShouldSpec({

    should("calculate estimated LED power in watts from battery voltage and LED current") {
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
})
