package org.happycode.karoo.lupinepiko.extension

import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.DataPoint
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.StreamState
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.happycode.karoo.lupinepiko.adapters.ble.DefaultLupineBleGateway
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel

@OptIn(ExperimentalCoroutinesApi::class)
class LupineNumericDataTypeTest : ShouldSpec({

    val voltageDataTypeId = DataType.dataTypeId(
        LupinePikoExtension.EXTENSION_ID,
        LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
    )

    fun sampleTelemetry(
        batteryVoltage: Double = 7.8,
        temperatureCelsius: Double = 35.0,
    ) = LightTelemetry(
        model = LupineModel.PIKO_R_2019,
        hardwareRevision = 6,
        softwareRevision = 5,
        isLampOff = false,
        batteryVoltage = batteryVoltage,
        ledCurrentAmps = 1.5,
        maxCurrentAmps = 3.0,
        consumedAh = 1.1,
        temperatureCelsius = temperatureCelsius,
    )

    fun voltageStreaming(value: Double) =
        StreamState.Streaming(DataPoint(dataTypeId = voltageDataTypeId, values = mapOf(DataType.Field.SINGLE to value)))

    fun createDataType(
        gateway: DefaultLupineBleGateway,
        scope: CoroutineScope,
        typeId: String = LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
        decimals: Int = 2,
        selector: (LightTelemetry) -> Double? = { it.batteryVoltage },
    ) = LupineNumericDataType(
        extension = LupinePikoExtension.EXTENSION_ID,
        typeId = typeId,
        gateway = gateway,
        scope = scope,
        decimals = decimals,
        valueSelector = selector,
    )

    fun recordingEmitter(emitted: MutableList<StreamState>) = mockk<Emitter<StreamState>>(relaxed = true) {
        every { onNext(capture(emitted)) } returns Unit
    }

    should("emit Searching when lamp is connected but telemetry is not yet available") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = false))
            val emitted = mutableListOf<StreamState>()

            // when
            createDataType(gateway = gateway, scope = backgroundScope).startStream(recordingEmitter(emitted))
            gateway.onConnectionChanged(true)

            // then
            emitted shouldBe listOf(StreamState.Searching)
        }
    }

    should("emit Streaming with mapped telemetry value when connected lamp reports new telemetry") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
            val emitted = mutableListOf<StreamState>()

            // when
            createDataType(gateway = gateway, scope = backgroundScope).startStream(recordingEmitter(emitted))
            gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.92))
            gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.65))

            // then
            emitted shouldBe listOf(StreamState.Searching, voltageStreaming(7.92), voltageStreaming(7.65))
        }
    }

    should("round streamed value to configured decimals when raw telemetry has floating point noise") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
            val emitted = mutableListOf<StreamState>()
            val dataType = createDataType(gateway = gateway, scope = backgroundScope, decimals = 1)

            // when
            dataType.startStream(recordingEmitter(emitted))
            gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 12.150000000000002))

            // then
            emitted shouldBe listOf(StreamState.Searching, voltageStreaming(12.2))
        }
    }

    should("emit NotAvailable when value selector returns null for an invalid reading") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
            val emitted = mutableListOf<StreamState>()
            val dataType = createDataType(
                gateway = gateway,
                scope = backgroundScope,
                typeId = LupineNumericDataType.TYPE_LAMP_TEMPERATURE,
                decimals = 0,
                selector = { it.validTemperatureCelsius },
            )

            // when
            dataType.startStream(recordingEmitter(emitted))
            gateway.onTelemetryReceived(sampleTelemetry(temperatureCelsius = -1.0))

            // then
            emitted shouldBe listOf(StreamState.Searching, StreamState.NotAvailable)
        }
    }

    should("emit Searching again when lamp disconnects after streaming telemetry") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
            val emitted = mutableListOf<StreamState>()

            // when
            createDataType(gateway = gateway, scope = backgroundScope).startStream(recordingEmitter(emitted))
            gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.4))
            gateway.onConnectionChanged(false)

            // then
            emitted shouldBe listOf(StreamState.Searching, voltageStreaming(7.4), StreamState.Searching)
        }
    }

    should("emit Searching again when telemetry is lost while lamp stays connected") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
            val emitted = mutableListOf<StreamState>()

            // when
            createDataType(gateway = gateway, scope = backgroundScope).startStream(recordingEmitter(emitted))
            gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.4))
            gateway.onTelemetryLost()

            // then
            emitted shouldBe listOf(StreamState.Searching, voltageStreaming(7.4), StreamState.Searching)
        }
    }

    should("not emit duplicate StreamState values when unrelated light state changes") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val gateway = DefaultLupineBleGateway(
                initialState = LightState(
                    currentMode = LightMode.MAX,
                    isConnected = true,
                    telemetry = sampleTelemetry(batteryVoltage = 7.5),
                ),
                commandSender = {},
            )
            val emitted = mutableListOf<StreamState>()

            // when
            createDataType(gateway = gateway, scope = backgroundScope).startStream(recordingEmitter(emitted))
            gateway.applyMode(LightMode.DIMMED)
            gateway.applyMode(LightMode.HIGH)

            // then
            emitted shouldBe listOf(voltageStreaming(7.5))
        }
    }

    should("stop collecting updates when stream emitter is cancelled") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
            val emitted = mutableListOf<StreamState>()
            val emitter = recordingEmitter(emitted)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

            // when
            createDataType(gateway = gateway, scope = backgroundScope).startStream(emitter)
            gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.9))
            cancelSlot.captured.invoke()
            gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 6.8))

            // then
            emitted shouldBe listOf(StreamState.Searching, voltageStreaming(7.9))
        }
    }
})
