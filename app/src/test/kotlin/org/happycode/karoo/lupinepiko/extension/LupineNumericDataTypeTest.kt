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
import org.happycode.karoo.lupinepiko.adapters.ble.DefaultLupineBleGateway
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel

@OptIn(ExperimentalCoroutinesApi::class)
class LupineNumericDataTypeTest : ShouldSpec({

    fun sampleTelemetry(
        batteryVoltage: Double = 7.8,
        consumedAh: Double = 1.1,
        ledCurrentAmps: Double = 1.5,
        temperatureCelsius: Double = 35.0,
    ) = LightTelemetry(
        model = LupineModel.PIKO_R_2019,
        hardwareRevision = 6,
        softwareRevision = 5,
        isLampOff = false,
        batteryVoltage = batteryVoltage,
        ledCurrentAmps = ledCurrentAmps,
        maxCurrentAmps = 3.0,
        consumedAh = consumedAh,
        temperatureCelsius = temperatureCelsius,
    )

    fun createDataType(
        gateway: DefaultLupineBleGateway,
        typeId: String = LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
        selector: (LightTelemetry) -> Double? = { it.batteryVoltage },
    ) = LupineNumericDataType(
        extension = LupinePikoExtension.EXTENSION_ID,
        typeId = typeId,
        gateway = gateway,
        scope = CoroutineScope(UnconfinedTestDispatcher()),
        valueSelector = selector,
    )

    should("emit Searching when lamp is disconnected or telemetry is not yet available") {
        // given
        val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = false))
        val dataType = createDataType(gateway = gateway)
        val emitted = mutableListOf<StreamState>()
        val emitter = mockk<Emitter<StreamState>>(relaxed = true)
        every { emitter.onNext(capture(emitted)) } returns Unit

        // when
        dataType.startStream(emitter)
        gateway.onConnectionChanged(true)

        // then
        emitted shouldBe listOf(StreamState.Searching)
    }

    should("emit Streaming with mapped telemetry value when connected and telemetry updates") {
        // given
        val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
        val dataType = createDataType(
            gateway = gateway,
            typeId = LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
            selector = { it.batteryVoltage },
        )
        val emitted = mutableListOf<StreamState>()
        val emitter = mockk<Emitter<StreamState>>(relaxed = true)
        every { emitter.onNext(capture(emitted)) } returns Unit

        // when
        dataType.startStream(emitter)
        gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.92))
        gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.65))

        // then
        val expectedId = DataType.dataTypeId(
            LupinePikoExtension.EXTENSION_ID,
            LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
        )
        emitted shouldBe listOf(
            StreamState.Searching,
            StreamState.Streaming(DataPoint(dataTypeId = expectedId, values = mapOf(DataType.Field.SINGLE to 7.92))),
            StreamState.Streaming(DataPoint(dataTypeId = expectedId, values = mapOf(DataType.Field.SINGLE to 7.65))),
        )
    }

    should("emit NotAvailable when value selector returns null for an invalid reading") {
        // given
        val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
        val dataType = createDataType(
            gateway = gateway,
            typeId = LupineNumericDataType.TYPE_LAMP_TEMPERATURE,
            selector = { telemetry -> telemetry.temperatureCelsius.takeIf { it >= 0.0 } },
        )
        val emitted = mutableListOf<StreamState>()
        val emitter = mockk<Emitter<StreamState>>(relaxed = true)
        every { emitter.onNext(capture(emitted)) } returns Unit

        // when
        dataType.startStream(emitter)
        gateway.onTelemetryReceived(sampleTelemetry(temperatureCelsius = -1.0))

        // then
        emitted shouldBe listOf(StreamState.Searching, StreamState.NotAvailable)
    }

    should("emit Searching again when lamp disconnects after streaming telemetry") {
        // given
        val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
        val dataType = createDataType(gateway = gateway)
        val emitted = mutableListOf<StreamState>()
        val emitter = mockk<Emitter<StreamState>>(relaxed = true)
        every { emitter.onNext(capture(emitted)) } returns Unit

        // when
        dataType.startStream(emitter)
        gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.4))
        gateway.onConnectionChanged(false)

        // then
        val expectedId = DataType.dataTypeId(
            LupinePikoExtension.EXTENSION_ID,
            LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
        )
        emitted shouldBe listOf(
            StreamState.Searching,
            StreamState.Streaming(DataPoint(dataTypeId = expectedId, values = mapOf(DataType.Field.SINGLE to 7.4))),
            StreamState.Searching,
        )
    }

    should("not emit duplicate StreamState values when unrelated light state changes") {
        // given
        val gateway = DefaultLupineBleGateway(
            initialState = LightState(
                currentMode = LightMode.MAX,
                isConnected = true,
                telemetry = sampleTelemetry(batteryVoltage = 7.5),
            ),
        )
        val dataType = createDataType(gateway = gateway)
        val emitted = mutableListOf<StreamState>()
        val emitter = mockk<Emitter<StreamState>>(relaxed = true)
        every { emitter.onNext(capture(emitted)) } returns Unit

        // when
        dataType.startStream(emitter)
        gateway.applyMode(LightMode.DIMMED)
        gateway.applyMode(LightMode.HIGH)

        // then
        emitted.size shouldBe 1
    }

    should("stop collecting updates when stream emitter is cancelled") {
        // given
        val gateway = DefaultLupineBleGateway(initialState = LightState(isConnected = true))
        val dataType = createDataType(gateway = gateway)
        val emitted = mutableListOf<StreamState>()
        val emitter = mockk<Emitter<StreamState>>(relaxed = true)
        val cancelSlot = slot<() -> Unit>()
        every { emitter.onNext(capture(emitted)) } returns Unit
        every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

        // when
        dataType.startStream(emitter)
        gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 7.9))
        cancelSlot.captured.invoke()
        gateway.onTelemetryReceived(sampleTelemetry(batteryVoltage = 6.8))

        // then
        emitted.size shouldBe 2
    }
})
