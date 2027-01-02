package org.happycode.karoo.lupinepiko.adapters.ble

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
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

    context("DefaultLupineBleGateway with a Nano AF") {
        should("send low beam then main button press for a bright mode") {
            // given
            val sentPayloads = mutableListOf<List<Byte>>()
            val gateway = nanoGateway { sentPayloads.add(it.toList()) }

            // when
            gateway.applyMode(LightMode.HIGH)

            // then
            sentPayloads shouldBe listOf(listOf<Byte>(0x74, 0x12), listOf<Byte>(0x74, 0x11))
            gateway.state.value.currentMode shouldBe LightMode.HIGH
        }

        should("send only the secondary button press for a dimmed mode") {
            // given
            val sentPayloads = mutableListOf<List<Byte>>()
            val gateway = nanoGateway { sentPayloads.add(it.toList()) }

            // when
            gateway.applyMode(LightMode.DIMMED)

            // then
            sentPayloads shouldBe listOf(listOf<Byte>(0x74, 0x12))
            gateway.state.value.currentMode shouldBe LightMode.DIMMED
        }

        should("send the main button off command for off") {
            // given
            val sentPayloads = mutableListOf<List<Byte>>()
            val gateway = nanoGateway { sentPayloads.add(it.toList()) }

            // when
            gateway.applyMode(LightMode.OFF)

            // then
            sentPayloads shouldBe listOf(listOf<Byte>(0x74, 0x31))
        }

        should("finish the high beam button sequence before sending off when both are requested at once") {
            runTest {
                // given
                val lowBeamPress = listOf<Byte>(0x74, 0x12)
                val mainButtonPress = listOf<Byte>(0x74, 0x11)
                val offPress = listOf<Byte>(0x74, 0x31)
                val sentPayloads = mutableListOf<List<Byte>>()
                val gateway = nanoGateway(buttonStepDelay = 500.milliseconds) { sentPayloads.add(it.toList()) }

                // when
                launch { gateway.applyMode(LightMode.HIGH) }
                runCurrent()
                launch { gateway.applyMode(LightMode.OFF) }
                runCurrent()

                // then
                sentPayloads shouldBe listOf(lowBeamPress)

                // when
                advanceUntilIdle()

                // then
                sentPayloads shouldBe listOf(lowBeamPress, mainButtonPress, offPress)
                gateway.state.value.currentMode shouldBe LightMode.OFF
            }
        }

        should("keep the state of the last command when two commands overlap") {
            // given
            val firstWrite = CompletableDeferred<Unit>()
            val sentPayloads = mutableListOf<List<Byte>>()
            val gateway = nanoGateway { payload ->
                sentPayloads.add(payload.toList())
                if (sentPayloads.size == 1) {
                    firstWrite.await()
                }
            }
            val scope = CoroutineScope(ImmediateDispatcher)
            scope.launch { gateway.applyMode(LightMode.DIMMED) }
            scope.launch { gateway.applyMode(LightMode.OFF) }

            // when
            firstWrite.complete(Unit)

            // then
            sentPayloads shouldBe listOf(listOf<Byte>(0x74, 0x12), listOf<Byte>(0x74, 0x31))
            gateway.state.value.currentMode shouldBe LightMode.OFF
        }

        should("use the lamp model that became known while the command was waiting") {
            runTest {
                // given
                val firstWrite = CompletableDeferred<Unit>()
                val sentPayloads = mutableListOf<List<Byte>>()
                val gateway = DefaultLupineBleGateway(
                    initialState = LightState(isConnected = true),
                    commandSender = { payload ->
                        sentPayloads.add(payload.toList())
                        if (sentPayloads.size == 1) {
                            firstWrite.await()
                        }
                    },
                )
                launch { gateway.applyMode(LightMode.OFF) }
                launch { gateway.applyMode(LightMode.DIMMED) }
                runCurrent()

                // when
                gateway.onTelemetryReceived(nanoTelemetry())
                firstWrite.complete(Unit)
                runCurrent()

                // then
                sentPayloads shouldBe listOf(listOf<Byte>(0x74, 0x31), listOf<Byte>(0x74, 0x12))
            }
        }

        should("finish the high beam button sequence before sending status polls and button commands") {
            runTest {
                // given
                val sentPayloads = mutableListOf<List<Byte>>()
                val gateway = nanoGateway(buttonStepDelay = 500.milliseconds) { sentPayloads.add(it.toList()) }

                // when
                launch { gateway.applyMode(LightMode.HIGH) }
                runCurrent()
                launch { gateway.pollStatus() }
                launch { gateway.sendButtonSwitch() }
                launch { gateway.sendStepUp() }
                launch { gateway.sendStepDown() }
                runCurrent()

                // then
                sentPayloads shouldBe listOf(listOf<Byte>(0x74, 0x12))

                // when
                advanceUntilIdle()

                // then
                sentPayloads shouldBe listOf(
                    listOf<Byte>(0x74, 0x12),
                    listOf<Byte>(0x74, 0x11),
                    listOf<Byte>(0x74, 0x00),
                    listOf<Byte>(0x74, 0x11),
                    listOf<Byte>(0x74, 0x41),
                    listOf<Byte>(0x74, 0x42),
                )
            }
        }

        should("follow the lamp when high beam was switched on with the physical remote") {
            // given
            val gateway = nanoGateway {}

            // when
            gateway.onTelemetryReceived(nanoTelemetry(isHighBeamActive = true))

            // then
            gateway.state.value.currentMode.isBright shouldBe true
        }

        should("follow the lamp when it falls back from high beam to low beam") {
            // given
            val gateway = nanoGateway {}
            gateway.onTelemetryReceived(nanoTelemetry(isHighBeamActive = true))

            // when
            gateway.onTelemetryReceived(nanoTelemetry(isHighBeamActive = false))

            // then
            gateway.state.value.currentMode shouldBe LightMode.DIMMED
        }

        should("keep a chosen bright mode while the lamp keeps reporting high beam") {
            // given
            val gateway = nanoGateway {}
            gateway.onTelemetryReceived(nanoTelemetry())
            gateway.applyMode(LightMode.MAX)

            // when
            gateway.onTelemetryReceived(nanoTelemetry(isHighBeamActive = true))

            // then
            gateway.state.value.currentMode shouldBe LightMode.MAX
        }

        should("keep using virtual buttons after telemetry is lost") {
            // given
            val sentPayloads = mutableListOf<List<Byte>>()
            val gateway = nanoGateway { sentPayloads.add(it.toList()) }
            gateway.onTelemetryLost()

            // when
            gateway.applyMode(LightMode.DIMMED)

            // then
            gateway.state.value.telemetry shouldBe null
            gateway.state.value.model shouldBe LupineModel.NANO_AF
            sentPayloads shouldBe listOf(listOf<Byte>(0x74, 0x12))
        }

        should("forget the lamp model when the connection ends") {
            // given
            val gateway = nanoGateway {}

            // when
            gateway.onConnectionChanged(false)

            // then
            gateway.state.value.model shouldBe null
        }

        should("report off when the lamp reports off") {
            // given
            val gateway = nanoGateway {}
            gateway.onTelemetryReceived(nanoTelemetry(isHighBeamActive = true))

            // when
            gateway.onTelemetryReceived(nanoTelemetry(isLampOff = true))

            // then
            gateway.state.value.currentMode shouldBe LightMode.OFF
        }
    }
})

private object ImmediateDispatcher : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
}

private fun nanoGateway(
    buttonStepDelay: Duration = Duration.ZERO,
    commandSender: suspend (ByteArray) -> Unit,
): DefaultLupineBleGateway =
    DefaultLupineBleGateway(
        initialState = LightState(isConnected = true),
        commandSender = commandSender,
        buttonStepDelay = buttonStepDelay,
    ).also { gateway -> gateway.onTelemetryReceived(nanoTelemetry()) }

private fun nanoTelemetry(
    isLampOff: Boolean = false,
    isHighBeamActive: Boolean = false,
): LightTelemetry = LightTelemetry(
    model = LupineModel.NANO_AF,
    hardwareRevision = 0,
    softwareRevision = 0,
    isLampOff = isLampOff,
    batteryVoltage = 8.8,
    ledCurrentAmps = 0.0,
    maxCurrentAmps = 0.0,
    consumedAh = 0.0,
    temperatureCelsius = 3.0,
    isHighBeamActive = isHighBeamActive,
)
