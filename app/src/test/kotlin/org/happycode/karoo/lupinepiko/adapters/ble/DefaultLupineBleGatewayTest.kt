package org.happycode.karoo.lupinepiko.adapters.ble

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel

class DefaultLupineBleGatewayTest : ShouldSpec({

    context("DefaultLupineBleGateway") {
        should("send encoded bytes and update state for button commands and telemetry") {
            // given
            val sentPayloads = mutableListOf<ByteArray>()
            val gateway = DefaultLupineBleGateway(
                initialState = LightState(isConnected = true),
                commandSender = { bytes -> sentPayloads.add(bytes) },
            )

            // when
            gateway.applyMode(LightMode.MAX)
            gateway.sendButtonSwitch()
            gateway.sendStepUp()
            gateway.sendStepDown()
            gateway.pollStatus()
            gateway.onConnectionChanged(true)

            // then
            sentPayloads.size shouldBe 5
            sentPayloads[0] shouldBe byteArrayOf(0x6D, 0x26, 0x00, 0xE8.toByte(), 0x41)
            sentPayloads[1] shouldBe byteArrayOf(0x74, 0x11)
            sentPayloads[2] shouldBe byteArrayOf(0x74, 0x41)
            sentPayloads[3] shouldBe byteArrayOf(0x74, 0x42)
            sentPayloads[4] shouldBe byteArrayOf(0x74, 0x00)
            gateway.state.value.isConnected shouldBe true
        }

        should("mark currentMode as OFF when telemetry reports lamp off") {
            // given
            val gateway = DefaultLupineBleGateway(
                initialState = LightState(isConnected = true),
                commandSender = {},
            )
            gateway.applyMode(LightMode.HIGH)

            // when
            gateway.onTelemetryReceived(
                LightTelemetry(
                    model = LupineModel.PIKO_R_2019,
                    hardwareRevision = 6,
                    softwareRevision = 3,
                    isLampOff = true,
                    batteryVoltage = 8.1,
                    ledCurrentAmps = 0.0,
                    maxCurrentAmps = 0.0,
                    consumedAh = 0.5,
                    temperatureCelsius = 22.0,
                )
            )

            // then
            gateway.state.value.currentMode shouldBe LightMode.OFF
            gateway.state.value.previousBrightMode shouldBe LightMode.HIGH
        }

        should("retain previous bright mode when switching from bright mode to non bright mode") {
            // given
            val gateway = DefaultLupineBleGateway(
                initialState = LightState(
                    currentMode = LightMode.HIGH,
                    previousBrightMode = LightMode.MAX,
                    isConnected = true,
                ),
                commandSender = {},
            )

            // when
            gateway.applyMode(LightMode.DIMMED)

            // then
            gateway.state.value.currentMode shouldBe LightMode.DIMMED
            gateway.state.value.previousBrightMode shouldBe LightMode.HIGH
        }

        should("clear command sender only when expected sender matches") {
            // given
            val firstSent = mutableListOf<ByteArray>()
            val secondSent = mutableListOf<ByteArray>()
            val firstSender: suspend (ByteArray) -> Unit = { firstSent.add(it) }
            val secondSender: suspend (ByteArray) -> Unit = { secondSent.add(it) }
            val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))

            gateway.setCommandSender(firstSender)
            gateway.setCommandSender(secondSender)

            // when
            gateway.clearCommandSender(firstSender)
            val activePollResult = gateway.pollStatus()

            // then
            activePollResult.isSuccess shouldBe true
            firstSent.size shouldBe 0
            secondSent.size shouldBe 1

            // when
            gateway.clearCommandSender(secondSender)
            val clearedPollResult = gateway.pollStatus()

            // then
            clearedPollResult.isFailure shouldBe true
            secondSent.size shouldBe 1
        }

        should("clear cached telemetry but keep connection when telemetry is reported lost") {
            // given
            val telemetry = LightTelemetry(
                model = LupineModel.PIKO_R_2019,
                hardwareRevision = 6,
                softwareRevision = 3,
                isLampOff = false,
                batteryVoltage = 7.9,
                ledCurrentAmps = 1.2,
                maxCurrentAmps = 3.0,
                consumedAh = 0.6,
                temperatureCelsius = 28.0,
            )
            val gateway = DefaultLupineBleGateway(initialState = LightState(currentMode = LightMode.HIGH))
            gateway.onTelemetryReceived(telemetry)

            // when
            gateway.onTelemetryLost()

            // then
            gateway.state.value.isConnected shouldBe true
            gateway.state.value.telemetry shouldBe null
            gateway.state.value.currentMode shouldBe LightMode.HIGH
        }

        should("clear cached telemetry when connection is lost to prevent stale readings") {
            // given
            val gateway = DefaultLupineBleGateway()
            gateway.onTelemetryReceived(
                LightTelemetry(
                    model = LupineModel.PIKO_R_2019,
                    hardwareRevision = 6,
                    softwareRevision = 3,
                    isLampOff = false,
                    batteryVoltage = 7.9,
                    ledCurrentAmps = 1.2,
                    maxCurrentAmps = 3.0,
                    consumedAh = 0.6,
                    temperatureCelsius = 28.0,
                ),
            )
            gateway.state.value.telemetry shouldBe LightTelemetry(
                model = LupineModel.PIKO_R_2019,
                hardwareRevision = 6,
                softwareRevision = 3,
                isLampOff = false,
                batteryVoltage = 7.9,
                ledCurrentAmps = 1.2,
                maxCurrentAmps = 3.0,
                consumedAh = 0.6,
                temperatureCelsius = 28.0,
            )

            // when
            gateway.onConnectionChanged(false)

            // then
            gateway.state.value.isConnected shouldBe false
            gateway.state.value.telemetry shouldBe null
        }

        should("fail commands and keep state unchanged when command sender is missing") {
            // given
            val gateway = DefaultLupineBleGateway(
                initialState = LightState(
                    currentMode = LightMode.MAX,
                    isConnected = true,
                ),
            )

            // when
            val applyResult = gateway.applyMode(LightMode.DIMMED)
            val switchResult = gateway.sendButtonSwitch()
            val stepUpResult = gateway.sendStepUp()
            val stepDownResult = gateway.sendStepDown()
            val pollResult = gateway.pollStatus()

            // then
            applyResult.isFailure shouldBe true
            switchResult.isFailure shouldBe true
            stepUpResult.isFailure shouldBe true
            stepDownResult.isFailure shouldBe true
            pollResult.isFailure shouldBe true
            gateway.state.value.currentMode shouldBe LightMode.MAX
        }

        should("fail commands and keep state unchanged when lamp is disconnected") {
            // given
            val sentPayloads = mutableListOf<ByteArray>()
            val gateway = DefaultLupineBleGateway(
                initialState = LightState(
                    currentMode = LightMode.MAX,
                    isConnected = false,
                ),
                commandSender = { bytes -> sentPayloads.add(bytes) },
            )

            // when
            val applyResult = gateway.applyMode(LightMode.DIMMED)
            val switchResult = gateway.sendButtonSwitch()
            val stepUpResult = gateway.sendStepUp()
            val stepDownResult = gateway.sendStepDown()
            val pollResult = gateway.pollStatus()

            // then
            applyResult.isFailure shouldBe true
            switchResult.isFailure shouldBe true
            stepUpResult.isFailure shouldBe true
            stepDownResult.isFailure shouldBe true
            pollResult.isFailure shouldBe true
            sentPayloads.size shouldBe 0
            gateway.state.value.currentMode shouldBe LightMode.MAX
        }

        should("fail and keep state unchanged after command sender is cleared") {
            // given
            val sentPayloads = mutableListOf<ByteArray>()
            val sender: suspend (ByteArray) -> Unit = { bytes -> sentPayloads.add(bytes) }
            val gateway = DefaultLupineBleGateway(initialState = LightState(currentMode = LightMode.MAX, isConnected = true))
            gateway.setCommandSender(sender)

            // when
            gateway.clearCommandSender(sender)
            val result = gateway.applyMode(LightMode.DIMMED)

            // then
            result.isFailure shouldBe true
            sentPayloads.size shouldBe 0
            gateway.state.value.currentMode shouldBe LightMode.MAX
        }

        should("keep state unchanged when command sender throws") {
            // given
            val gateway = DefaultLupineBleGateway(
                initialState = LightState(
                    currentMode = LightMode.MAX,
                    isConnected = true,
                ),
                commandSender = { throw IllegalStateException("GATT write failed") },
            )

            // when
            val result = gateway.applyMode(LightMode.DIMMED)

            // then
            result.isFailure shouldBe true
            gateway.state.value.currentMode shouldBe LightMode.MAX
        }
    }
})
