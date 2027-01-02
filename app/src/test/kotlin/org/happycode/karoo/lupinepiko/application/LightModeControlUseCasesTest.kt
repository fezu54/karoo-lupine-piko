package org.happycode.karoo.lupinepiko.application

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import org.happycode.karoo.lupinepiko.adapters.ble.DefaultLupineBleGateway
import org.happycode.karoo.lupinepiko.adapters.storage.SharedPrefsLightConfigRepository
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel
import org.happycode.karoo.lupinepiko.domain.QuickDimConfig

class LightModeControlUseCasesTest : ShouldSpec({

    fun connectedGateway(initialState: LightState = LightState()) = DefaultLupineBleGateway(
        initialState = initialState.copy(isConnected = true),
        commandSender = {},
    )

    context("QuickDimToggleUseCase") {
        should("switch immediately from bright mode to dimmed mode and remember previous bright mode") {
            // given
            val gateway = connectedGateway(
                LightState(
                    currentMode = LightMode.HIGH,
                    previousBrightMode = LightMode.MAX,
                ),
            )
            val configRepo = SharedPrefsLightConfigRepository()
            val quickDimToggle = QuickDimToggleUseCase(gateway = gateway, configRepository = configRepo)

            // when
            val result = quickDimToggle().getOrThrow()

            // then
            result.currentMode shouldBe LightMode.DIMMED
            result.previousBrightMode shouldBe LightMode.HIGH
        }

        should("restore previous bright mode when toggling while already dimmed") {
            // given
            val gateway = connectedGateway(
                LightState(
                    currentMode = LightMode.DIMMED,
                    previousBrightMode = LightMode.MEDIUM,
                ),
            )
            val configRepo = SharedPrefsLightConfigRepository()
            val quickDimToggle = QuickDimToggleUseCase(gateway = gateway, configRepository = configRepo)

            // when
            val result = quickDimToggle().getOrThrow()

            // then
            result.currentMode shouldBe LightMode.MEDIUM
            result.previousBrightMode shouldBe LightMode.MEDIUM
        }

        should("turn on to configured high beam mode when toggling from OFF") {
            // given
            val gateway = connectedGateway(LightState(currentMode = LightMode.OFF))
            val configRepo = SharedPrefsLightConfigRepository(
                initialConfig = QuickDimConfig(highBeamMode = LightMode.MAX),
            )
            val quickDimToggle = QuickDimToggleUseCase(gateway = gateway, configRepository = configRepo)

            // when
            val result = quickDimToggle().getOrThrow()

            // then
            result.currentMode shouldBe LightMode.MAX
        }

        should("reflect updated high-beam and dimmed presets immediately when toggled") {
            // given
            val gateway = connectedGateway(LightState(currentMode = LightMode.OFF))
            val configRepo = SharedPrefsLightConfigRepository()
            val quickDimToggle = QuickDimToggleUseCase(gateway, configRepository = configRepo)

            // when
            configRepo.updateHighBeamMode(LightMode.HIGH)
            configRepo.updateDimmedMode(LightMode.DIFFUSE)
            val turnedOn = quickDimToggle().getOrThrow()
            val dimmed = quickDimToggle().getOrThrow()
            val restored = quickDimToggle().getOrThrow()

            // then
            turnedOn.currentMode shouldBe LightMode.HIGH
            dimmed.currentMode shouldBe LightMode.DIFFUSE
            restored.currentMode shouldBe LightMode.HIGH
        }

        should("restore to configured high-beam preset when turning on from dimmed without prior bright mode") {
            // given
            val gateway = connectedGateway(LightState(currentMode = LightMode.DIMMED))
            val configRepo = SharedPrefsLightConfigRepository()
            configRepo.updateHighBeamMode(LightMode.MEDIUM)
            val quickDimToggle = QuickDimToggleUseCase(gateway, configRepository = configRepo)

            // when
            val result = quickDimToggle().getOrThrow()

            // then
            result.currentMode shouldBe LightMode.MEDIUM
        }

        should("turn a Nano AF on to low beam instead of the high beam preset when toggling from OFF") {
            // given
            val gateway = connectedGateway(
                LightState(currentMode = LightMode.OFF, telemetry = nanoAfTelemetry()),
            )
            val configRepo = SharedPrefsLightConfigRepository(
                initialConfig = QuickDimConfig(highBeamMode = LightMode.MAX),
            )
            val quickDimToggle = QuickDimToggleUseCase(gateway = gateway, configRepository = configRepo)

            // when
            val result = quickDimToggle().getOrThrow()

            // then
            result.currentMode shouldBe LightMode.DIMMED
        }
    }

    context("CycleLightModeUseCase") {
        should("cycle sequentially through configured modes and wrap around") {
            // given
            val gateway = connectedGateway(LightState(currentMode = LightMode.OFF))
            val configRepo = SharedPrefsLightConfigRepository(
                initialConfig = QuickDimConfig(
                    cycleModes = listOf(LightMode.DIMMED, LightMode.MEDIUM, LightMode.MAX),
                ),
            )
            val cycleMode = CycleLightModeUseCase(gateway, configRepository = configRepo)

            // when & then
            cycleMode().getOrThrow().currentMode shouldBe LightMode.DIMMED
            cycleMode().getOrThrow().currentMode shouldBe LightMode.MEDIUM
            cycleMode().getOrThrow().currentMode shouldBe LightMode.MAX
            cycleMode().getOrThrow().currentMode shouldBe LightMode.DIMMED
        }

        should("reflect toggled cycle modes immediately when cycling") {
            // given
            val gateway = connectedGateway(LightState(currentMode = LightMode.OFF))
            val configRepo = SharedPrefsLightConfigRepository()
            configRepo.updateCycleModes(listOf(LightMode.DIFFUSE, LightMode.HIGH))
            configRepo.toggleCycleMode(LightMode.MAX)
            val cycleMode = CycleLightModeUseCase(gateway, configRepository = configRepo)

            // when & then
            cycleMode().getOrThrow().currentMode shouldBe LightMode.DIFFUSE
            cycleMode().getOrThrow().currentMode shouldBe LightMode.HIGH
            cycleMode().getOrThrow().currentMode shouldBe LightMode.MAX
            cycleMode().getOrThrow().currentMode shouldBe LightMode.DIFFUSE
        }
    }

    context("SetLightModeUseCase and TogglePowerUseCase") {
        should("set explicit light mode and toggle power off and back to previous bright mode") {
            // given
            val gateway = connectedGateway()
            val configRepo = SharedPrefsLightConfigRepository()
            val setMode = SetLightModeUseCase(gateway)
            val togglePower = TogglePowerUseCase(gateway = gateway, configRepository = configRepo)

            // when
            val afterSet = setMode(LightMode.HIGH).getOrThrow()
            val afterOff = togglePower().getOrThrow()
            val afterRestore = togglePower().getOrThrow()

            // then
            afterSet.currentMode shouldBe LightMode.HIGH
            afterOff.currentMode shouldBe LightMode.OFF
            afterRestore.currentMode shouldBe LightMode.HIGH
        }

        should("turn on to the configured high beam mode when there is no previous bright mode") {
            // given
            val togglePower = TogglePowerUseCase(
                gateway = connectedGateway(LightState(currentMode = LightMode.OFF)),
                configRepository = SharedPrefsLightConfigRepository(
                    initialConfig = QuickDimConfig(highBeamMode = LightMode.MEDIUM),
                ),
            )

            // when
            val result = togglePower().getOrThrow()

            // then
            result.currentMode shouldBe LightMode.MEDIUM
        }

        should("switch a Nano AF on to low beam even when the previous mode was high beam") {
            // given
            val telemetry = LightTelemetry(
                model = LupineModel.NANO_AF,
                hardwareRevision = 0,
                softwareRevision = 0,
                isLampOff = true,
                batteryVoltage = 8.4,
                ledCurrentAmps = 0.0,
                maxCurrentAmps = 0.0,
                consumedAh = 0.0,
                temperatureCelsius = 20.0,
            )
            val gateway = connectedGateway(
                LightState(
                    currentMode = LightMode.OFF,
                    previousBrightMode = LightMode.MAX,
                    telemetry = telemetry,
                ),
            )
            val togglePower = TogglePowerUseCase(
                gateway = gateway,
                configRepository = SharedPrefsLightConfigRepository(),
            )

            // when
            val result = togglePower().getOrThrow()

            // then
            result.currentMode shouldBe LightMode.DIMMED
        }
    }
})

private fun nanoAfTelemetry() = LightTelemetry(
    model = LupineModel.NANO_AF,
    hardwareRevision = 0,
    softwareRevision = 0,
    isLampOff = false,
    batteryVoltage = 8.4,
    ledCurrentAmps = 0.0,
    maxCurrentAmps = 0.0,
    consumedAh = 0.0,
    temperatureCelsius = 20.0,
)
