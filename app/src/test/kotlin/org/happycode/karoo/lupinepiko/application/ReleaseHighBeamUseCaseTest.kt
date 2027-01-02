package org.happycode.karoo.lupinepiko.application

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import org.happycode.karoo.lupinepiko.adapters.ble.DefaultLupineBleGateway
import org.happycode.karoo.lupinepiko.adapters.ble.LupinePacketCodec
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel

class ReleaseHighBeamUseCaseTest : ShouldSpec({

    fun telemetry(model: LupineModel) = LightTelemetry(
        model = model,
        hardwareRevision = 0,
        softwareRevision = 0,
        isLampOff = false,
        batteryVoltage = 8.8,
        ledCurrentAmps = 0.0,
        maxCurrentAmps = 0.0,
        consumedAh = 0.0,
        temperatureCelsius = 3.0,
    )

    class Fixture(model: LupineModel, mode: LightMode, isConnected: Boolean = true) {
        val sentPayloads = mutableListOf<List<Byte>>()
        val gateway = DefaultLupineBleGateway(
            initialState = LightState(
                currentMode = mode,
                isConnected = isConnected,
                telemetry = telemetry(model),
            ),
            commandSender = { sentPayloads += it.toList() },
        )
        val releaseHighBeam = ReleaseHighBeamUseCase(gateway)
    }

    should("switch a Nano AF from high beam to low beam") {
        // given
        val fixture = Fixture(model = LupineModel.NANO_AF, mode = LightMode.HIGH)

        // when
        fixture.releaseHighBeam()

        // then
        fixture.gateway.state.value.currentMode shouldBe LightMode.DIMMED
        fixture.sentPayloads shouldBe listOf(LupinePacketCodec.encodeDownSideSwitch().toList())
    }

    should("return the failure when the low beam command cannot be sent") {
        // given
        val gateway = DefaultLupineBleGateway(
            initialState = LightState(
                currentMode = LightMode.HIGH,
                isConnected = true,
                model = LupineModel.NANO_AF,
            ),
            commandSender = { error("BLE write failed") },
        )

        // when
        val result = ReleaseHighBeamUseCase(gateway)()

        // then
        result?.isFailure shouldBe true
        gateway.state.value.currentMode shouldBe LightMode.HIGH
    }

    should("do nothing when there is no telemetry and the lamp model is unknown") {
        // given
        val sentPayloads = mutableListOf<List<Byte>>()
        val gateway = DefaultLupineBleGateway(
            initialState = LightState(currentMode = LightMode.HIGH, isConnected = true, telemetry = null),
            commandSender = { sentPayloads += it.toList() },
        )

        // when
        val result = ReleaseHighBeamUseCase(gateway)()

        // then
        result shouldBe null
        sentPayloads shouldBe emptyList()
    }

    should("leave a Nano AF alone when it already shows low beam") {
        // given
        val fixture = Fixture(model = LupineModel.NANO_AF, mode = LightMode.DIMMED)

        // when
        fixture.releaseHighBeam()

        // then
        fixture.gateway.state.value.currentMode shouldBe LightMode.DIMMED
        fixture.sentPayloads shouldBe emptyList()
    }

    should("leave a Nano AF alone when it is off") {
        // given
        val fixture = Fixture(model = LupineModel.NANO_AF, mode = LightMode.OFF)

        // when
        fixture.releaseHighBeam()

        // then
        fixture.gateway.state.value.currentMode shouldBe LightMode.OFF
        fixture.sentPayloads shouldBe emptyList()
    }

    should("leave a Piko in its bright mode") {
        // given
        val fixture = Fixture(model = LupineModel.PIKO_R_2019, mode = LightMode.MAX)

        // when
        fixture.releaseHighBeam()

        // then
        fixture.gateway.state.value.currentMode shouldBe LightMode.MAX
        fixture.sentPayloads shouldBe emptyList()
    }

    should("not fail when the lamp is not connected") {
        // given
        val fixture = Fixture(model = LupineModel.NANO_AF, mode = LightMode.HIGH, isConnected = false)

        // when
        fixture.releaseHighBeam()

        // then
        fixture.sentPayloads shouldBe emptyList()
    }
})
