package org.happycode.karoo.lupinepiko.application

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.happycode.karoo.lupinepiko.adapters.ble.DefaultLupineBleGateway
import org.happycode.karoo.lupinepiko.adapters.ble.LupinePacketCodec
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel

@OptIn(ExperimentalCoroutinesApi::class)
class HighBeamConnectGuardTest : ShouldSpec({

    fun telemetry(model: LupineModel, isHighBeamActive: Boolean) = LightTelemetry(
        model = model,
        hardwareRevision = 0,
        softwareRevision = 0,
        isLampOff = false,
        batteryVoltage = 8.8,
        ledCurrentAmps = 0.0,
        maxCurrentAmps = 0.0,
        consumedAh = 0.0,
        temperatureCelsius = 3.0,
        isHighBeamActive = isHighBeamActive,
    )

    class Fixture {
        val sentPayloads = mutableListOf<List<Byte>>()
        val gateway = DefaultLupineBleGateway(
            initialState = LightState(),
            commandSender = { sentPayloads += it.toList() },
        )
        val testScope = TestScope(StandardTestDispatcher())
        val lowBeamPayloads = listOf(LupinePacketCodec.encodeDownSideSwitch().toList())

        init {
            HighBeamConnectGuard(gateway).start(testScope.backgroundScope)
            testScope.runCurrent()
        }

        fun connectWithStatus(model: LupineModel, isHighBeamActive: Boolean) {
            gateway.onConnectionChanged(true)
            gateway.onTelemetryReceived(telemetry(model, isHighBeamActive))
            testScope.runCurrent()
        }
    }

    should("switch to low beam when the first status after connecting shows high beam on a Nano AF") {
        // given
        val fixture = Fixture()

        // when
        fixture.connectWithStatus(model = LupineModel.NANO_AF, isHighBeamActive = true)

        // then
        fixture.gateway.state.value.currentMode shouldBe LightMode.DIMMED
        fixture.sentPayloads shouldBe fixture.lowBeamPayloads
    }

    should("keep low beam untouched when the first status shows no high beam") {
        // given
        val fixture = Fixture()

        // when
        fixture.connectWithStatus(model = LupineModel.NANO_AF, isHighBeamActive = false)

        // then
        fixture.sentPayloads shouldBe emptyList()
    }

    should("do nothing on a Piko") {
        // given
        val fixture = Fixture()

        // when
        fixture.connectWithStatus(model = LupineModel.PIKO_R_2019, isHighBeamActive = true)

        // then
        fixture.sentPayloads shouldBe emptyList()
    }

    should("wait for the first status before acting") {
        // given
        val fixture = Fixture()

        // when
        fixture.gateway.onConnectionChanged(true)
        fixture.testScope.runCurrent()

        // then
        fixture.sentPayloads shouldBe emptyList()
    }

    should("keep high beam that the rider switches on later in the same connection") {
        // given
        val fixture = Fixture()
        fixture.connectWithStatus(model = LupineModel.NANO_AF, isHighBeamActive = false)

        // when
        fixture.gateway.onTelemetryReceived(telemetry(LupineModel.NANO_AF, isHighBeamActive = true))
        fixture.testScope.runCurrent()

        // then
        fixture.sentPayloads shouldBe emptyList()
        fixture.gateway.state.value.currentMode shouldBe LightMode.HIGH
    }

    should("report the error when switching to low beam fails") {
        // given
        val writeError = IllegalStateException("BLE write failed")
        val reportedErrors = mutableListOf<Throwable>()
        val gateway = DefaultLupineBleGateway(commandSender = { throw writeError })
        val testScope = TestScope(StandardTestDispatcher())
        HighBeamConnectGuard(
            gateway = gateway,
            onReleaseFailed = { reportedErrors += it },
        ).start(testScope.backgroundScope)

        // when
        gateway.onConnectionChanged(true)
        gateway.onTelemetryReceived(telemetry(LupineModel.NANO_AF, isHighBeamActive = true))
        testScope.runCurrent()

        // then
        reportedErrors shouldBe listOf(writeError)
    }

    should("switch to low beam again after a reconnect shows high beam") {
        // given
        val fixture = Fixture()
        fixture.connectWithStatus(model = LupineModel.NANO_AF, isHighBeamActive = true)
        fixture.gateway.onConnectionChanged(false)
        fixture.testScope.runCurrent()

        // when
        fixture.connectWithStatus(model = LupineModel.NANO_AF, isHighBeamActive = true)

        // then
        fixture.sentPayloads shouldBe fixture.lowBeamPayloads + fixture.lowBeamPayloads
    }
})
