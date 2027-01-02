package org.happycode.karoo.lupinepiko.extension

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.ConnectionStatus
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.Device
import io.hammerhead.karooext.models.DeviceEvent
import io.hammerhead.karooext.models.OnConnectionStatus
import io.hammerhead.karooext.models.ReleaseBluetooth
import io.hammerhead.karooext.models.RequestBluetooth
import io.hammerhead.karooext.models.StreamState
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.happycode.karoo.lupinepiko.adapters.ble.DefaultLupineBleGateway
import org.happycode.karoo.lupinepiko.adapters.ble.LupineBleManager
import org.happycode.karoo.lupinepiko.adapters.ble.LupinePacketCodec
import org.happycode.karoo.lupinepiko.adapters.storage.SharedPrefsLightConfigRepository
import org.happycode.karoo.lupinepiko.application.BatteryAlertDispatcher
import org.happycode.karoo.lupinepiko.application.CycleLightModeUseCase
import org.happycode.karoo.lupinepiko.application.QuickDimToggleUseCase
import org.happycode.karoo.lupinepiko.application.ReleaseHighBeamUseCase
import org.happycode.karoo.lupinepiko.application.TogglePowerUseCase
import org.happycode.karoo.lupinepiko.domain.BatteryAlertLevel
import org.happycode.karoo.lupinepiko.domain.BleConnectionState
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel
import org.happycode.karoo.lupinepiko.domain.QuickDimConfig
import org.happycode.karoo.lupinepiko.domain.RideStatus

@OptIn(ExperimentalCoroutinesApi::class)
class LupinePikoExtensionTest : ShouldSpec({

    lateinit var extension: LupinePikoExtension
    lateinit var gateway: DefaultLupineBleGateway

    fun createTestExtension(
        bluetoothStateFlow: Flow<Boolean> = flowOf(true),
        scope: CoroutineScope = CoroutineScope(UnconfinedTestDispatcher()),
        bleManagerFactory: (String, CoroutineScope) -> LupineBleManager = { _, _ -> mockk(relaxed = true) },
        statusPollIntervalMs: Long = LupinePikoExtension.DEFAULT_STATUS_POLL_INTERVAL_MS,
        telemetryTimeoutMs: Long = LupinePikoExtension.DEFAULT_TELEMETRY_TIMEOUT_MS,
        batteryAlertDispatcher: BatteryAlertDispatcher = BatteryAlertDispatcher { _, _ -> },
        isConnected: Boolean = true,
        commandSender: (suspend (ByteArray) -> Unit)? = {},
        initialMode: LightMode = LightMode.MAX,
        telemetry: LightTelemetry? = null,
        configRepo: SharedPrefsLightConfigRepository = SharedPrefsLightConfigRepository(),
        rideMotionProviderFactory: (Context) -> KarooRideMotionProvider = { mockk(relaxed = true) },
        karooSystem: KarooSystemService = mockk(relaxed = true),
        karooSystemFactory: (Context) -> KarooSystemService = { karooSystem },
        leaseIdGenerator: () -> String = { "test-lease-id" },
    ): LupinePikoExtension {
        gateway = if (commandSender != null) {
            DefaultLupineBleGateway(
                initialState = LightState(currentMode = initialMode, isConnected = isConnected, telemetry = telemetry),
                commandSender = commandSender,
            )
        } else {
            DefaultLupineBleGateway(
                initialState = LightState(currentMode = initialMode, isConnected = isConnected, telemetry = telemetry),
            )
        }
        return LupinePikoExtension(
            defaultScope = scope,
            scanSettingsFactory = { mockk(relaxed = true) },
            bluetoothStateFlowFactory = { bluetoothStateFlow },
            bleManagerFactory = bleManagerFactory,
            gateway = gateway,
            quickDimToggleUseCase = QuickDimToggleUseCase(gateway = gateway, configRepository = configRepo),
            cycleLightModeUseCase = CycleLightModeUseCase(gateway = gateway, configRepository = configRepo),
            togglePowerUseCase = TogglePowerUseCase(gateway = gateway, configRepository = configRepo),
            releaseHighBeamUseCase = ReleaseHighBeamUseCase(gateway),
            statusPollIntervalMs = statusPollIntervalMs,
            telemetryTimeoutMs = telemetryTimeoutMs,
            batteryAlertDispatcher = batteryAlertDispatcher,
            configRepository = configRepo,
            rideMotionProviderFactory = rideMotionProviderFactory,
            karooSystemFactory = karooSystemFactory,
            leaseIdGenerator = leaseIdGenerator,
        )
    }

    fun nanoTelemetry(isHighBeamActive: Boolean = false) = LightTelemetry(
        model = LupineModel.NANO_AF,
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

    fun setupScanningEnvironment(
        spyExtension: LupinePikoExtension
    ): Pair<ScanCallback, Emitter<Device>> {
        val bluetoothManager = mockk<BluetoothManager>()
        val bluetoothAdapter = mockk<BluetoothAdapter>()
        val scanner = mockk<BluetoothLeScanner>(relaxed = true)
        val emitter = mockk<Emitter<Device>>(relaxed = true)
        val scanCallbackSlot = slot<ScanCallback>()

        every { spyExtension.checkSelfPermission(any()) } returns PackageManager.PERMISSION_GRANTED
        every { spyExtension.getSystemService(BluetoothManager::class.java) } returns bluetoothManager
        every { bluetoothManager.adapter } returns bluetoothAdapter
        every { bluetoothAdapter.isEnabled } returns true
        every { bluetoothAdapter.bluetoothLeScanner } returns scanner
        every { scanner.startScan(any<List<ScanFilter>>(), any(), capture(scanCallbackSlot)) } returns Unit

        spyExtension.startScan(emitter)
        return scanCallbackSlot.captured to emitter
    }

    beforeEach {
        extension = createTestExtension()
    }

    afterEach {
        unmockkAll()
    }

    should("handle missing permission when start scan is called") {
        // given
        val spyExtension = spyk(extension)
        every { spyExtension.checkSelfPermission(any()) } returns PackageManager.PERMISSION_DENIED
        val emitter = mockk<Emitter<Device>>(relaxed = true)

        // when
        spyExtension.startScan(emitter)

        // then
        verify { emitter.setCancellable(any()) }
    }

    should("match and emit device when scan result has Lupine Piko name") {
        // given
        val spyExtension = spyk(extension)
        val (scanCallback, emitter) = setupScanningEnvironment(spyExtension)

        val result = mockk<ScanResult>(relaxed = true) {
            every { device.address } returns "11:22:33:44:55:66"
            every { device.name } returns "Lupine Piko"
            every { scanRecord?.deviceName } returns "Lupine Piko"
        }

        // when
        scanCallback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, result)

        // then
        verify {
            emitter.onNext(
                match {
                    it.uid == "piko-11:22:33:44:55:66" &&
                        it.dataTypes == listOf(
                            DataType.dataTypeId(
                                LupinePikoExtension.EXTENSION_ID,
                                LupineGraphicalDataType.TYPE_LIGHT_CONTROL,
                            ),
                            DataType.dataTypeId(
                                LupinePikoExtension.EXTENSION_ID,
                                LupineGraphicalDataType.TYPE_BRIGHTNESS_BAR,
                            ),
                            DataType.dataTypeId(
                                LupinePikoExtension.EXTENSION_ID,
                                LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
                            ),
                            DataType.dataTypeId(
                                LupinePikoExtension.EXTENSION_ID,
                                LupineNumericDataType.TYPE_CONSUMED_CAPACITY,
                            ),
                            DataType.dataTypeId(
                                LupinePikoExtension.EXTENSION_ID,
                                LupineNumericDataType.TYPE_LED_POWER,
                            ),
                            DataType.dataTypeId(
                                LupinePikoExtension.EXTENSION_ID,
                                LupineNumericDataType.TYPE_LAMP_TEMPERATURE,
                            ),
                        )
                }
            )
        }
    }

    should("not emit device when scan result does not match Lupine Piko criteria") {
        // given
        val spyExtension = spyk(extension)
        val (scanCallback, emitter) = setupScanningEnvironment(spyExtension)

        val result = mockk<ScanResult>(relaxed = true) {
            every { device.address } returns "99:99:99:99:99:99"
            every { device.name } returns "OtherDevice"
            every { scanRecord?.deviceName } returns "OtherDevice"
        }

        // when
        scanCallback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, result)

        // then
        verify(exactly = 0) { emitter.onNext(any()) }
    }

    should("pause scan when bluetooth transitions to disabled") {
        // given
        val bluetoothStateFlow = MutableStateFlow(true)
        val extensionWithFlow = createTestExtension(
            bluetoothStateFlow = bluetoothStateFlow,
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        val spyExtension = spyk(extensionWithFlow)
        val bluetoothManager = mockk<BluetoothManager>()
        val bluetoothAdapter = mockk<BluetoothAdapter>()
        val scanner = mockk<BluetoothLeScanner>(relaxed = true)
        val emitter = mockk<Emitter<Device>>(relaxed = true)

        every { spyExtension.checkSelfPermission(any()) } returns PackageManager.PERMISSION_GRANTED
        every { spyExtension.getSystemService(BluetoothManager::class.java) } returns bluetoothManager
        every { bluetoothManager.adapter } returns bluetoothAdapter
        every { bluetoothAdapter.isEnabled } returns true
        every { bluetoothAdapter.bluetoothLeScanner } returns scanner
        every { scanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) } returns Unit
        every { scanner.stopScan(any<ScanCallback>()) } returns Unit

        // when
        spyExtension.startScan(emitter)

        // then
        verify(exactly = 1) { scanner.startScan(any<List<ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }

        // when
        bluetoothStateFlow.value = false

        // then
        verify(exactly = 1) { scanner.stopScan(any<ScanCallback>()) }
    }

    should("register cancellable and start bleManager when connectDevice is called") {
        // given
        val bleManager = mockk<LupineBleManager>(relaxed = true) {
            every { connectionState } returns MutableStateFlow(BleConnectionState.DISCONNECTED)
            every { notificationsEnabled } returns MutableSharedFlow()
            every { incomingData } returns MutableSharedFlow()
        }
        val extensionWithBle = createTestExtension(bleManagerFactory = { _, _ -> bleManager })
        val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)

        // when
        extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)

        // then
        verify { emitter.setCancellable(any()) }
        verify(exactly = 1) { bleManager.start() }
    }

    should("forward connection state telemetry and commands between bleManager gateway and emitter") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val notificationsEnabledFlow = MutableSharedFlow<Unit>()
            val incomingDataFlow = MutableSharedFlow<ByteArray>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns notificationsEnabledFlow
                every { incomingData } returns incomingDataFlow
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

            // when
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)
            connectionStateFlow.value = BleConnectionState.SEARCHING
            connectionStateFlow.value = BleConnectionState.CONNECTED
            notificationsEnabledFlow.emit(Unit)

            val statusPacket = byteArrayOf(
                0x74, 0x26, 0x05, 0x20, 0x04, 100, 0, 90,
                116, 0, 125, 0, 1, 232.toByte(), 0, 0,
            )
            incomingDataFlow.emit(statusPacket)
            gateway.applyMode(LightMode.DIMMED)

            // then
            verify { emitter.onNext(OnConnectionStatus(ConnectionStatus.SEARCHING)) }
            verify { emitter.onNext(OnConnectionStatus(ConnectionStatus.CONNECTED)) }
            gateway.state.value.isConnected shouldBe true
            gateway.state.value.telemetry?.softwareRevision shouldBe 5
            coVerify { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }
            coVerify {
                bleManager.writeCommand(
                    LupinePacketCodec.encodeDirectMode(
                        mode = LightMode.DIMMED,
                        softwareRevision = 5,
                    ),
                )
            }

            // when cancelled
            cancelSlot.captured.invoke()

            // then
            verify(exactly = 1) { bleManager.stop() }
            gateway.state.value.isConnected shouldBe false
        }
    }

    should("not wipe newer connection state or command sender when older connectDevice is cancelled") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val firstStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val secondStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val firstManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns firstStateFlow
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns MutableSharedFlow()
            }
            val secondManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns secondStateFlow
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns MutableSharedFlow()
            }
            var invocationCount = 0
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ ->
                    invocationCount++
                    if (invocationCount == 1) firstManager else secondManager
                },
            )
            val firstEmitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val secondEmitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val firstCancelSlot = slot<() -> Unit>()
            every { firstEmitter.setCancellable(capture(firstCancelSlot)) } returns Unit

            // when
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", firstEmitter)
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", secondEmitter)
            secondStateFlow.value = BleConnectionState.CONNECTED

            firstCancelSlot.captured.invoke()
            gateway.applyMode(LightMode.DIMMED)

            // then
            verify(exactly = 1) { firstManager.stop() }
            verify(exactly = 0) { secondManager.stop() }
            gateway.state.value.isConnected shouldBe true
            coVerify(exactly = 0) { firstManager.writeCommand(any()) }
            coVerify(exactly = 1) {
                secondManager.writeCommand(LupinePacketCodec.encodeDirectMode(mode = LightMode.DIMMED))
            }
        }
    }

    should("ignore connectDevice when uid has no valid MAC address") {
        // given
        var factoryCalled = false
        val extensionWithBle = createTestExtension(
            bleManagerFactory = { _, _ ->
                factoryCalled = true
                mockk(relaxed = true)
            },
        )
        val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)

        // when
        extensionWithBle.connectDevice("invalid-uid", emitter)

        // then
        factoryCalled shouldBe false
        verify { emitter.setCancellable(any()) }
    }

    should("execute quick dim cycle and power actions when handleAction is called") {
        // when
        extension.handleAction(LupinePikoExtension.ACTION_TOGGLE_DIM)
        val afterDim = gateway.state.value.currentMode

        extension.handleAction(LupinePikoExtension.ACTION_TOGGLE_DIM)
        val afterRestore = gateway.state.value.currentMode

        extension.handleAction(LupinePikoExtension.ACTION_CYCLE_MODE)
        val afterCycle = gateway.state.value.currentMode

        extension.handleAction(LupinePikoExtension.ACTION_TOGGLE_POWER)
        val afterPowerOff = gateway.state.value.currentMode

        // then
        afterDim shouldBe LightMode.DIMMED
        afterRestore shouldBe LightMode.MAX
        afterCycle shouldBe LightMode.DIMMED
        afterPowerOff shouldBe LightMode.OFF
    }

    should("expose light control brightness bar and numeric telemetry data types when types are queried") {
        // then
        extension.types.map { it.typeId } shouldBe listOf(
            LupineGraphicalDataType.TYPE_LIGHT_CONTROL,
            LupineGraphicalDataType.TYPE_BRIGHTNESS_BAR,
            LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
            LupineNumericDataType.TYPE_CONSUMED_CAPACITY,
            LupineNumericDataType.TYPE_LED_POWER,
            LupineNumericDataType.TYPE_LAMP_TEMPERATURE,
        )
    }

    should("periodically poll status when connected and stop polling when disconnected or cancelled") {
        val testDispatcher = StandardTestDispatcher()
        runTest(testDispatcher) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val notificationsEnabledFlow = MutableSharedFlow<Unit>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns notificationsEnabledFlow
                every { incomingData } returns MutableSharedFlow()
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                statusPollIntervalMs = 3_000L,
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

            // when - connect and enable notifications
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)
            runCurrent()
            connectionStateFlow.value = BleConnectionState.CONNECTED
            notificationsEnabledFlow.emit(Unit)
            runCurrent()

            // then - initial poll sent immediately
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when - 6 seconds pass while connected
            advanceTimeBy(3_000L)
            runCurrent()
            advanceTimeBy(3_000L)
            runCurrent()

            // then - two periodic polls sent
            coVerify(exactly = 3) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when - disconnected for 9 seconds
            connectionStateFlow.value = BleConnectionState.DISCONNECTED
            advanceTimeBy(9_000L)
            runCurrent()

            // then - polling paused while disconnected
            coVerify(exactly = 3) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when - reconnected and notifications re-enabled
            connectionStateFlow.value = BleConnectionState.CONNECTED
            notificationsEnabledFlow.emit(Unit)
            runCurrent()
            advanceTimeBy(3_000L)
            runCurrent()

            // then - polling resumed
            coVerify(exactly = 5) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when - cancelled
            cancelSlot.captured.invoke()
            advanceTimeBy(9_000L)
            runCurrent()

            // then - no further polls
            coVerify(exactly = 5) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }
        }
    }

    should("dispatch low and critical battery alerts and preserve alert state when lamp reconnects") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val incomingDataFlow = MutableSharedFlow<ByteArray>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns incomingDataFlow
            }
            val dispatchedAlerts = mutableListOf<Pair<BatteryAlertLevel, Double>>()
            val extensionWithAlerts = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                batteryAlertDispatcher = BatteryAlertDispatcher { level, voltage ->
                    dispatchedAlerts.add(level to voltage)
                },
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)

            fun statusPacket(adUAkku: Int): ByteArray = byteArrayOf(
                0x74, 0x26, 0x05, 0x20, 0x04, 10, 0, adUAkku.toByte(),
                116, 0, 125, 0, 1, 232.toByte(), 0, 0,
            )

            // when
            extensionWithAlerts.connectDevice("piko-11:22:33:44:55:66", emitter)
            connectionStateFlow.value = BleConnectionState.CONNECTED
            incomingDataFlow.emit(statusPacket(adUAkku = 80)) // 7.20 V -> healthy
            incomingDataFlow.emit(statusPacket(adUAkku = 72)) // 6.48 V (1/2) -> wait for confirmation
            incomingDataFlow.emit(statusPacket(adUAkku = 72)) // 6.48 V (2/2) -> LOW
            incomingDataFlow.emit(statusPacket(adUAkku = 72)) // 6.48 V -> suppressed
            connectionStateFlow.value = BleConnectionState.DISCONNECTED
            connectionStateFlow.value = BleConnectionState.CONNECTED
            incomingDataFlow.emit(statusPacket(adUAkku = 72)) // 6.48 V -> suppressed across reconnect
            incomingDataFlow.emit(statusPacket(adUAkku = 72)) // 6.48 V -> suppressed across reconnect
            incomingDataFlow.emit(statusPacket(adUAkku = 67)) // 6.03 V (1/2) -> wait for confirmation
            incomingDataFlow.emit(statusPacket(adUAkku = 67)) // 6.03 V (2/2) -> CRITICAL
            connectionStateFlow.value = BleConnectionState.DISCONNECTED
            connectionStateFlow.value = BleConnectionState.CONNECTED
            incomingDataFlow.emit(statusPacket(adUAkku = 67)) // 6.03 V -> suppressed across reconnect
            incomingDataFlow.emit(statusPacket(adUAkku = 67)) // 6.03 V -> suppressed across reconnect

            // then
            dispatchedAlerts.size shouldBe 2
            dispatchedAlerts[0].first shouldBe BatteryAlertLevel.LOW
            dispatchedAlerts[0].second shouldBe (6.48 plusOrMinus 0.01)
            dispatchedAlerts[1].first shouldBe BatteryAlertLevel.CRITICAL
            dispatchedAlerts[1].second shouldBe (6.03 plusOrMinus 0.01)
        }
    }

    should("stream rounded voltage capacity power and temperature when telemetry packets arrive") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val incomingDataFlow = MutableSharedFlow<ByteArray>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns incomingDataFlow
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
            )
            val voltageStates = mutableListOf<StreamState>()
            val capacityStates = mutableListOf<StreamState>()
            val powerStates = mutableListOf<StreamState>()
            val temperatureStates = mutableListOf<StreamState>()

            fun bindStream(typeId: String, target: MutableList<StreamState>) {
                val emitter = mockk<Emitter<StreamState>>(relaxed = true)
                every { emitter.onNext(capture(target)) } returns Unit
                extensionWithBle.types.first { it.typeId == typeId }.startStream(emitter)
            }

            bindStream(LupineNumericDataType.TYPE_BATTERY_VOLTAGE, voltageStates)
            bindStream(LupineNumericDataType.TYPE_CONSUMED_CAPACITY, capacityStates)
            bindStream(LupineNumericDataType.TYPE_LED_POWER, powerStates)
            bindStream(LupineNumericDataType.TYPE_LAMP_TEMPERATURE, temperatureStates)

            val validTempPacket = byteArrayOf(
                0x74, 0x26, 0x05, 0x20, 0x04, 100, 0, 90,
                116, 0, 154.toByte(), 0, 1, 232.toByte(), 0, 0,
            )
            val invalidTempPacket = byteArrayOf(
                0x74, 0x26, 0x05, 0x20, 0x04, 100, 0, 90,
                116, 0, 240.toByte(), 0, 1, 232.toByte(), 0, 0,
            )

            // when
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", mockk(relaxed = true))
            connectionStateFlow.value = BleConnectionState.CONNECTED
            incomingDataFlow.emit(validTempPacket)
            incomingDataFlow.emit(invalidTempPacket)

            // then
            val voltageStreaming = voltageStates.last() as StreamState.Streaming
            voltageStreaming.dataPoint.values[DataType.Field.SINGLE] shouldBe 8.1

            val capacityStreaming = capacityStates.last() as StreamState.Streaming
            capacityStreaming.dataPoint.values[DataType.Field.SINGLE] shouldBe 1.3

            val powerStreaming = powerStates.last() as StreamState.Streaming
            powerStreaming.dataPoint.values[DataType.Field.SINGLE] shouldBe 12.1

            val validTempStreaming = temperatureStates[1] as StreamState.Streaming
            validTempStreaming.dataPoint.values[DataType.Field.SINGLE] shouldBe 40.0
            temperatureStates.last() shouldBe StreamState.NotAvailable
        }
    }

    should("clear stale telemetry when lamp stops answering while staying connected") {
        val testDispatcher = StandardTestDispatcher()
        runTest(testDispatcher) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val incomingDataFlow = MutableSharedFlow<ByteArray>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns incomingDataFlow
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                statusPollIntervalMs = 3_000L,
                telemetryTimeoutMs = 10_000L,
            )
            val voltageStates = mutableListOf<StreamState>()
            val voltageEmitter = mockk<Emitter<StreamState>>(relaxed = true)
            every { voltageEmitter.onNext(capture(voltageStates)) } returns Unit
            extensionWithBle.types
                .first { it.typeId == LupineNumericDataType.TYPE_BATTERY_VOLTAGE }
                .startStream(voltageEmitter)

            val statusPacket = byteArrayOf(
                0x74, 0x26, 0x05, 0x20, 0x04, 100, 0, 90,
                116, 0, 154.toByte(), 0, 1, 232.toByte(), 0, 0,
            )

            // when - first telemetry arrives
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", mockk(relaxed = true))
            runCurrent()
            connectionStateFlow.value = BleConnectionState.CONNECTED
            incomingDataFlow.emit(statusPacket)
            runCurrent()

            // then - streaming live telemetry
            (gateway.state.value.telemetry != null) shouldBe true
            (voltageStates.last() is StreamState.Streaming) shouldBe true

            // when - another packet arrives at 5s, resetting staleness timer
            advanceTimeBy(5_000L)
            runCurrent()
            incomingDataFlow.emit(statusPacket)
            runCurrent()
            advanceTimeBy(9_000L)
            runCurrent()

            // then - still fresh 9s after second packet
            (gateway.state.value.telemetry != null) shouldBe true

            // when - 10s elapses without a packet
            advanceTimeBy(1_000L)
            runCurrent()

            // then - connection preserved, stale telemetry cleared to Searching
            gateway.state.value.isConnected shouldBe true
            gateway.state.value.telemetry shouldBe null
            voltageStates.last() shouldBe StreamState.Searching
        }
    }

    should("keep Nano AF telemetry for twenty-five minutes without a new status") {
        val testDispatcher = StandardTestDispatcher()
        runTest(testDispatcher) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val incomingDataFlow = MutableSharedFlow<ByteArray>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns incomingDataFlow
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                statusPollIntervalMs = 3_000L,
                telemetryTimeoutMs = 10_000L,
            )
            val nanoStatusPacket = byteArrayOf(
                0x74, 0x90.toByte(), 0, 0x10, 0x01, 0, 0, 0x5F,
                0, 0, 0x0A, 0, 0, 0, 0, 0,
            )

            // when
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", mockk(relaxed = true))
            runCurrent()
            connectionStateFlow.value = BleConnectionState.CONNECTED
            incomingDataFlow.emit(nanoStatusPacket)
            runCurrent()
            advanceTimeBy(1_499_999L)
            runCurrent()

            // then
            (gateway.state.value.telemetry != null) shouldBe true

            // when
            advanceTimeBy(1L)
            runCurrent()

            // then
            gateway.state.value.telemetry shouldBe null
        }
    }

    should("keep Nano AF telemetry without a time limit when telemetry timeouts are disabled") {
        runTest(StandardTestDispatcher()) {
            // given
            val incomingDataFlow = MutableSharedFlow<ByteArray>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns MutableStateFlow(BleConnectionState.CONNECTED)
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns incomingDataFlow
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                telemetryTimeoutMs = 0L,
            )
            val nanoStatusPacket = byteArrayOf(
                0x74, 0x90.toByte(), 0, 0x10, 0x01, 0, 0, 0x5F,
                0, 0, 0x0A, 0, 0, 0, 0, 0,
            )

            // when
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", mockk(relaxed = true))
            runCurrent()
            incomingDataFlow.emit(nanoStatusPacket)
            runCurrent()
            advanceTimeBy(LupinePikoExtension.NANO_TELEMETRY_TIMEOUT_MS + 1L)
            runCurrent()

            // then
            gateway.state.value.telemetry?.model shouldBe LupineModel.NANO_AF
        }
    }

    should("connect alert dispatcher on create and disconnect it while cancelling scope when destroyed") {
        // given
        val lifecycleScope = CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob())
        val karooSystem = mockk<KarooSystemService>(relaxed = true)
        val dispatcher = KarooBatteryAlertDispatcher(karooSystemFactory = { karooSystem })
        val lifecycleExtension = createTestExtension(
            scope = lifecycleScope,
            batteryAlertDispatcher = dispatcher,
        )

        // when
        lifecycleExtension.onCreate()

        // then
        verify(exactly = 1) { karooSystem.connect(any()) }

        // when
        lifecycleExtension.onDestroy()

        // then
        verify(exactly = 1) { karooSystem.disconnect() }
        lifecycleScope.isActive shouldBe false
    }

    should("switch a Nano AF to low beam before stopping the connection when connectDevice is cancelled") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns MutableStateFlow(BleConnectionState.CONNECTED)
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns MutableSharedFlow()
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                initialMode = LightMode.HIGH,
                telemetry = nanoTelemetry(isHighBeamActive = true),
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)

            // when
            cancelSlot.captured.invoke()

            // then
            coVerifyOrder {
                bleManager.writeCommand(LupinePacketCodec.encodeDownSideSwitch())
                bleManager.stop()
            }
        }
    }

    should("stop the connection without sending commands when a Nano AF shows low beam on cancel") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns MutableStateFlow(BleConnectionState.CONNECTED)
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns MutableSharedFlow()
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                initialMode = LightMode.DIMMED,
                telemetry = nanoTelemetry(),
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)

            // when
            cancelSlot.captured.invoke()

            // then
            coVerify(exactly = 0) { bleManager.writeCommand(any()) }
            verify(exactly = 1) { bleManager.stop() }
        }
    }

    should("leave the lamp of a newer connection alone when an older connection is cancelled") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            fun connectedManager() = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns MutableStateFlow(BleConnectionState.CONNECTED)
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns MutableSharedFlow()
            }
            val olderManager = connectedManager()
            val newerManager = connectedManager()
            val managers = ArrayDeque(listOf(olderManager, newerManager))
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> managers.removeFirst() },
                initialMode = LightMode.HIGH,
                telemetry = nanoTelemetry(isHighBeamActive = true),
            )
            val olderEmitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelOlder = slot<() -> Unit>()
            every { olderEmitter.setCancellable(capture(cancelOlder)) } returns Unit
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", olderEmitter)
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", mockk(relaxed = true))

            // when
            cancelOlder.captured.invoke()

            // then
            coVerify(exactly = 0) { newerManager.writeCommand(any()) }
            verify(exactly = 1) { olderManager.stop() }
            verify(exactly = 0) { newerManager.stop() }
            gateway.state.value.currentMode shouldBe LightMode.HIGH
        }
    }

    should("stop the connection after the release timeout when the low beam command hangs") {
        runTest(StandardTestDispatcher()) {
            // given
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns MutableStateFlow(BleConnectionState.CONNECTED)
                every { notificationsEnabled } returns MutableSharedFlow()
                every { incomingData } returns MutableSharedFlow()
                coEvery { writeCommand(any()) } coAnswers { awaitCancellation() }
            }
            val karooSystem = mockk<KarooSystemService>(relaxed = true) {
                every { connect(any()) } answers { firstArg<(Boolean) -> Unit>().invoke(true) }
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                initialMode = LightMode.HIGH,
                telemetry = nanoTelemetry(isHighBeamActive = true),
                karooSystem = karooSystem,
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)
            runCurrent()

            // when
            cancelSlot.captured.invoke()
            advanceTimeBy(LupinePikoExtension.HIGH_BEAM_RELEASE_TIMEOUT_MS - 1L)
            runCurrent()

            // then
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeDownSideSwitch()) }
            verify(exactly = 0) { bleManager.stop() }

            // when
            advanceTimeBy(1L)
            runCurrent()

            // then
            verify(exactly = 1) { bleManager.stop() }
            verify(exactly = 1) { karooSystem.dispatch(ofType<ReleaseBluetooth>()) }
        }
    }

    should("cancel the scope after the release timeout when the low beam command hangs on destroy") {
        runTest(StandardTestDispatcher()) {
            // given
            val lifecycleScope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
            val lifecycleExtension = createTestExtension(
                scope = lifecycleScope,
                commandSender = { awaitCancellation() },
                initialMode = LightMode.HIGH,
                telemetry = nanoTelemetry(isHighBeamActive = true),
            )

            // when
            lifecycleExtension.onDestroy()
            advanceTimeBy(LupinePikoExtension.HIGH_BEAM_RELEASE_TIMEOUT_MS - 1L)
            runCurrent()

            // then
            lifecycleScope.isActive shouldBe true

            // when
            advanceTimeBy(1L)
            runCurrent()

            // then
            lifecycleScope.isActive shouldBe false
        }
    }

    should("switch a Nano AF to low beam before cancelling the scope when destroyed") {
        // given
        val lifecycleScope = CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob())
        val sentPayloads = mutableListOf<List<Byte>>()
        val lifecycleExtension = createTestExtension(
            scope = lifecycleScope,
            commandSender = { sentPayloads += it.toList() },
            initialMode = LightMode.HIGH,
            telemetry = nanoTelemetry(isHighBeamActive = true),
        )

        // when
        lifecycleExtension.onDestroy()

        // then
        sentPayloads shouldBe listOf(LupinePacketCodec.encodeDownSideSwitch().toList())
        lifecycleScope.isActive shouldBe false
    }

    should("switch a Nano AF to low beam when the first status after connecting shows high beam") {
        // given
        val lifecycleScope = CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob())
        val sentPayloads = mutableListOf<List<Byte>>()
        val lifecycleExtension = createTestExtension(
            scope = lifecycleScope,
            commandSender = { sentPayloads += it.toList() },
            isConnected = false,
            initialMode = LightMode.OFF,
        )
        lifecycleExtension.onCreate()

        // when
        gateway.onConnectionChanged(true)
        gateway.onTelemetryReceived(nanoTelemetry(isHighBeamActive = true))

        // then
        sentPayloads shouldBe listOf(LupinePacketCodec.encodeDownSideSwitch().toList())
        lifecycleScope.cancel()
    }

    should("delegate onBonusAction to handleAction") {
        // when
        extension.onBonusAction(LupinePikoExtension.ACTION_TOGGLE_DIM)

        // then
        gateway.state.value.currentMode shouldBe LightMode.DIMMED
    }

    should("parse MAC address from uid and match Lupine device names") {
        // then
        LupinePikoExtension.extractMacAddress("piko-11:22:33:44:55:66") shouldBe "11:22:33:44:55:66"
        LupinePikoExtension.extractMacAddress("invalid-uid") shouldBe null
        LupinePikoExtension.isLupineDeviceName("Lupine Piko R") shouldBe true
        LupinePikoExtension.isLupineDeviceName("Garmin Varia") shouldBe false
    }

    should("poll lamp status immediately and every two seconds while connected") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val notificationsEnabledFlow = MutableSharedFlow<Unit>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns notificationsEnabledFlow
                every { incomingData } returns MutableSharedFlow()
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                isConnected = false,
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

            // when
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)
            connectionStateFlow.value = BleConnectionState.CONNECTED
            notificationsEnabledFlow.emit(Unit)
            runCurrent()

            // then
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when
            advanceTimeBy(2_000L)
            runCurrent()
            advanceTimeBy(2_000L)
            runCurrent()

            // then
            coVerify(exactly = 3) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }
            cancelSlot.captured.invoke()
        }
    }

    should("poll a Nano AF only every ten minutes") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val notificationsEnabledFlow = MutableSharedFlow<Unit>()
            val incomingDataFlow = MutableSharedFlow<ByteArray>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns MutableStateFlow(BleConnectionState.CONNECTED)
                every { notificationsEnabled } returns notificationsEnabledFlow
                every { incomingData } returns incomingDataFlow
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                initialMode = LightMode.DIMMED,
                telemetry = null,
            )
            val nanoStatusPacket = byteArrayOf(
                0x74, 0x90.toByte(), 0, 0x10, 0x01, 0, 0, 0x5F,
                0, 0, 0x0A, 0, 0, 0, 0, 0,
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

            // when
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)
            notificationsEnabledFlow.emit(Unit)
            runCurrent()
            advanceTimeBy(1_500L)
            incomingDataFlow.emit(nanoStatusPacket)
            advanceTimeBy(599_999L)
            runCurrent()

            // then
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when
            advanceTimeBy(1L)
            runCurrent()

            // then
            coVerify(exactly = 2) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }
            cancelSlot.captured.invoke()
        }
    }

    should("keep the ten minute polling of a Nano AF after telemetry is lost") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val notificationsEnabledFlow = MutableSharedFlow<Unit>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns MutableStateFlow(BleConnectionState.CONNECTED)
                every { notificationsEnabled } returns notificationsEnabledFlow
                every { incomingData } returns MutableSharedFlow()
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                initialMode = LightMode.DIMMED,
                telemetry = nanoTelemetry(),
            )
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", mockk(relaxed = true))
            notificationsEnabledFlow.emit(Unit)
            runCurrent()

            // when
            gateway.onTelemetryLost()
            advanceTimeBy(LupinePikoExtension.NANO_STATUS_POLL_INTERVAL_MS + 10_000L)
            runCurrent()

            // then
            coVerify(exactly = 2) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }
        }
    }

    should("stop polling when disconnected and resume when notifications are re-enabled after reconnect") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val notificationsEnabledFlow = MutableSharedFlow<Unit>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns notificationsEnabledFlow
                every { incomingData } returns MutableSharedFlow()
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                isConnected = false,
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)
            connectionStateFlow.value = BleConnectionState.CONNECTED
            notificationsEnabledFlow.emit(Unit)
            runCurrent()
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when
            connectionStateFlow.value = BleConnectionState.DISCONNECTED
            runCurrent()
            advanceTimeBy(6_000L)
            runCurrent()

            // then
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when
            connectionStateFlow.value = BleConnectionState.CONNECTED
            notificationsEnabledFlow.emit(Unit)
            runCurrent()

            // then
            coVerify(exactly = 2) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when
            advanceTimeBy(2_000L)
            runCurrent()

            // then
            coVerify(exactly = 3) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }
            cancelSlot.captured.invoke()
        }
    }

    should("stop polling when connectDevice is cancelled") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val notificationsEnabledFlow = MutableSharedFlow<Unit>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns notificationsEnabledFlow
                every { incomingData } returns MutableSharedFlow()
            }
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                isConnected = false,
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)
            connectionStateFlow.value = BleConnectionState.CONNECTED
            notificationsEnabledFlow.emit(Unit)
            runCurrent()
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            // when
            cancelSlot.captured.invoke()
            advanceTimeBy(6_000L)
            runCurrent()

            // then
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }
        }
    }

    should("continue polling after a transient status poll write failure") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val connectionStateFlow = MutableStateFlow(BleConnectionState.DISCONNECTED)
            val notificationsEnabledFlow = MutableSharedFlow<Unit>()
            val bleManager = mockk<LupineBleManager>(relaxed = true) {
                every { connectionState } returns connectionStateFlow
                every { notificationsEnabled } returns notificationsEnabledFlow
                every { incomingData } returns MutableSharedFlow()
            }
            coEvery {
                bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll())
            } throws IllegalStateException("Transient GATT error") andThen Unit
            val extensionWithBle = createTestExtension(
                scope = backgroundScope,
                bleManagerFactory = { _, _ -> bleManager },
                isConnected = false,
            )
            val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
            val cancelSlot = slot<() -> Unit>()
            every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

            // when
            extensionWithBle.connectDevice("piko-11:22:33:44:55:66", emitter)
            connectionStateFlow.value = BleConnectionState.CONNECTED
            notificationsEnabledFlow.emit(Unit)
            runCurrent()
            coVerify(exactly = 1) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }

            advanceTimeBy(2_000L)
            runCurrent()

            // then
            coVerify(exactly = 2) { bleManager.writeCommand(LupinePacketCodec.encodeStatusPoll()) }
            cancelSlot.captured.invoke()
        }
    }

    should("keep light mode unchanged when handleAction runs while disconnected") {
        // given
        val disconnectedExtension = createTestExtension(
            isConnected = false,
            commandSender = null,
        )

        // when
        disconnectedExtension.handleAction(LupinePikoExtension.ACTION_TOGGLE_DIM)

        // then
        gateway.state.value.currentMode shouldBe LightMode.MAX
    }

    should("start and stop ride motion provider reactively when auto dim preference toggles") {
        runTest(UnconfinedTestDispatcher()) {
            // given
            val configRepo = SharedPrefsLightConfigRepository(
                initialConfig = QuickDimConfig(autoDimEnabled = false),
            )
            val motionProvider = mockk<KarooRideMotionProvider>(relaxed = true) {
                every { rideStatus } returns MutableStateFlow(RideStatus.IDLE)
                every { speedKmh } returns MutableStateFlow(null)
            }
            val spyExtension = spyk(
                createTestExtension(
                    scope = backgroundScope,
                    configRepo = configRepo,
                    rideMotionProviderFactory = { motionProvider },
                ),
            )
            every { spyExtension.applicationContext } returns null

            // when
            spyExtension.onCreate()

            // then
            verify(exactly = 0) { motionProvider.start() }

            // when
            configRepo.updateAutoDimEnabled(true)

            // then
            verify(exactly = 1) { motionProvider.start() }

            // when
            configRepo.updateAutoDimEnabled(false)

            // then
            verify(exactly = 1) { motionProvider.stop() }
        }
    }

    should("stop ride motion provider when extension is destroyed") {
        // given
        val lifecycleScope = CoroutineScope(UnconfinedTestDispatcher() + SupervisorJob())
        val configRepo = SharedPrefsLightConfigRepository(
            initialConfig = QuickDimConfig(autoDimEnabled = true),
        )
        val motionProvider = mockk<KarooRideMotionProvider>(relaxed = true) {
            every { rideStatus } returns MutableStateFlow(RideStatus.IDLE)
            every { speedKmh } returns MutableStateFlow(null)
        }
        val spyExtension = spyk(
            createTestExtension(
                scope = lifecycleScope,
                configRepo = configRepo,
                rideMotionProviderFactory = { motionProvider },
            ),
        )
        every { spyExtension.applicationContext } returns null

        // when
        spyExtension.onCreate()
        spyExtension.onDestroy()

        // then
        verify(exactly = 1) { motionProvider.start() }
        verify(exactly = 1) { motionProvider.stop() }
        lifecycleScope.isActive shouldBe false
    }

    fun stubScanMocks(spyExtension: LupinePikoExtension) {
        val bluetoothManager = mockk<BluetoothManager>()
        val bluetoothAdapter = mockk<BluetoothAdapter>()
        val scanner = mockk<BluetoothLeScanner>(relaxed = true)
        every { spyExtension.checkSelfPermission(any()) } returns PackageManager.PERMISSION_GRANTED
        every { spyExtension.getSystemService(BluetoothManager::class.java) } returns bluetoothManager
        every { bluetoothManager.adapter } returns bluetoothAdapter
        every { bluetoothAdapter.isEnabled } returns true
        every { bluetoothAdapter.bluetoothLeScanner } returns scanner
    }

    should("request Bluetooth lease during scan and release it before disconnecting when scan is cancelled") {
        // given
        val karooSystem = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers {
                firstArg<(Boolean) -> Unit>().invoke(true)
            }
        }
        val appContext = mockk<Context>(relaxed = true)
        var capturedContext: Context? = null
        val spyExtension = spyk(
            createTestExtension(
                karooSystemFactory = { ctx ->
                    capturedContext = ctx
                    karooSystem
                },
                leaseIdGenerator = { "1" },
            ),
        )
        every { spyExtension.applicationContext } returns appContext
        stubScanMocks(spyExtension)
        val emitter = mockk<Emitter<Device>>(relaxed = true)
        val cancelSlot = slot<() -> Unit>()
        every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

        // when
        spyExtension.startScan(emitter)

        // then
        capturedContext shouldBe appContext
        verify(exactly = 1) { karooSystem.dispatch(RequestBluetooth("karoo-lupine-piko:scan:1")) }

        // when
        cancelSlot.captured()

        // then
        verifyOrder {
            karooSystem.dispatch(ReleaseBluetooth("karoo-lupine-piko:scan:1"))
            karooSystem.disconnect()
        }
    }

    should("use distinct Bluetooth lease resource IDs for concurrent scans") {
        // given
        val karooSystem1 = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers {
                firstArg<(Boolean) -> Unit>().invoke(true)
            }
        }
        val karooSystem2 = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers {
                firstArg<(Boolean) -> Unit>().invoke(true)
            }
        }
        val karooSystems = ArrayDeque(listOf(karooSystem1, karooSystem2))
        val leaseIds = ArrayDeque(listOf("1", "2"))
        val spyExtension = spyk(
            createTestExtension(
                karooSystemFactory = { karooSystems.removeFirst() },
                leaseIdGenerator = { leaseIds.removeFirst() },
            ),
        )
        every { spyExtension.applicationContext } returns mockk(relaxed = true)
        stubScanMocks(spyExtension)
        val emitter1 = mockk<Emitter<Device>>(relaxed = true)
        val emitter2 = mockk<Emitter<Device>>(relaxed = true)
        val cancelSlot1 = slot<() -> Unit>()
        val cancelSlot2 = slot<() -> Unit>()
        every { emitter1.setCancellable(capture(cancelSlot1)) } returns Unit
        every { emitter2.setCancellable(capture(cancelSlot2)) } returns Unit

        // when
        spyExtension.startScan(emitter1)
        spyExtension.startScan(emitter2)

        // then
        verify(exactly = 1) { karooSystem1.dispatch(RequestBluetooth("karoo-lupine-piko:scan:1")) }
        verify(exactly = 1) { karooSystem2.dispatch(RequestBluetooth("karoo-lupine-piko:scan:2")) }

        // when
        cancelSlot1.captured()

        // then
        verifyOrder {
            karooSystem1.dispatch(ReleaseBluetooth("karoo-lupine-piko:scan:1"))
            karooSystem1.disconnect()
        }
        verify(exactly = 0) { karooSystem2.dispatch(ofType<ReleaseBluetooth>()) }
    }

    should("not request Bluetooth lease during scan when permission is missing") {
        // given
        val karooSystem = mockk<KarooSystemService>(relaxed = true)
        val spyExtension = spyk(createTestExtension(karooSystem = karooSystem))
        every { spyExtension.checkSelfPermission(any()) } returns PackageManager.PERMISSION_DENIED
        val emitter = mockk<Emitter<Device>>(relaxed = true)

        // when
        spyExtension.startScan(emitter)

        // then
        verify(exactly = 0) { karooSystem.connect(any()) }
        verify(exactly = 0) { karooSystem.dispatch(ofType<RequestBluetooth>()) }
    }

    should("not request Bluetooth lease during scan when Karoo system fails to connect") {
        // given
        val karooSystem = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers {
                firstArg<(Boolean) -> Unit>().invoke(false)
            }
        }
        val spyExtension = spyk(createTestExtension(karooSystem = karooSystem))
        every { spyExtension.applicationContext } returns mockk(relaxed = true)
        stubScanMocks(spyExtension)
        val emitter = mockk<Emitter<Device>>(relaxed = true)
        val cancelSlot = slot<() -> Unit>()
        every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

        // when
        spyExtension.startScan(emitter)

        // then
        verify(exactly = 0) { karooSystem.dispatch(ofType<RequestBluetooth>()) }

        // when
        cancelSlot.captured()

        // then
        verify(exactly = 0) { karooSystem.dispatch(ofType<ReleaseBluetooth>()) }
        verify(exactly = 1) { karooSystem.disconnect() }
    }

    should("not request Bluetooth lease when scan Karoo system connects after scan cancellation") {
        // given
        val connectCallbackSlot = slot<(Boolean) -> Unit>()
        val karooSystem = mockk<KarooSystemService>(relaxed = true) {
            every { connect(capture(connectCallbackSlot)) } returns Unit
        }
        val spyExtension = spyk(createTestExtension(karooSystem = karooSystem))
        every { spyExtension.applicationContext } returns mockk(relaxed = true)
        stubScanMocks(spyExtension)
        val emitter = mockk<Emitter<Device>>(relaxed = true)
        val cancelSlot = slot<() -> Unit>()
        every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

        // when
        spyExtension.startScan(emitter)
        cancelSlot.captured()
        connectCallbackSlot.captured(true)

        // then
        verify(exactly = 0) { karooSystem.dispatch(ofType<RequestBluetooth>()) }
        verify(exactly = 0) { karooSystem.dispatch(ofType<ReleaseBluetooth>()) }
    }

    should("request Bluetooth lease on connectDevice and release it before disconnecting when cancelled") {
        // given
        val karooSystem = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers {
                firstArg<(Boolean) -> Unit>().invoke(true)
            }
        }
        val appContext = mockk<Context>(relaxed = true)
        var capturedContext: Context? = null
        val bleManager = mockk<LupineBleManager>(relaxed = true) {
            every { connectionState } returns MutableStateFlow(BleConnectionState.DISCONNECTED)
            every { notificationsEnabled } returns MutableSharedFlow()
            every { incomingData } returns MutableSharedFlow()
        }
        val spyExtension = spyk(
            createTestExtension(
                bleManagerFactory = { _, _ -> bleManager },
                karooSystemFactory = { ctx ->
                    capturedContext = ctx
                    karooSystem
                },
                leaseIdGenerator = { "1" },
            ),
        )
        every { spyExtension.applicationContext } returns appContext
        val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
        val cancelSlot = slot<() -> Unit>()
        every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

        // when
        spyExtension.connectDevice("piko-11:22:33:44:55:66", emitter)

        // then
        capturedContext shouldBe appContext
        verify(exactly = 1) {
            karooSystem.dispatch(RequestBluetooth("karoo-lupine-piko:piko-11:22:33:44:55:66:1"))
        }

        // when
        cancelSlot.captured()

        // then
        verifyOrder {
            karooSystem.dispatch(ReleaseBluetooth("karoo-lupine-piko:piko-11:22:33:44:55:66:1"))
            karooSystem.disconnect()
        }
    }

    should("use distinct Bluetooth lease resource IDs for overlapping connectDevice calls on the same uid") {
        // given
        val karooSystem1 = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers {
                firstArg<(Boolean) -> Unit>().invoke(true)
            }
        }
        val karooSystem2 = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers {
                firstArg<(Boolean) -> Unit>().invoke(true)
            }
        }
        val karooSystems = ArrayDeque(listOf(karooSystem1, karooSystem2))
        val leaseIds = ArrayDeque(listOf("1", "2"))
        val bleManager = mockk<LupineBleManager>(relaxed = true) {
            every { connectionState } returns MutableStateFlow(BleConnectionState.DISCONNECTED)
            every { notificationsEnabled } returns MutableSharedFlow()
            every { incomingData } returns MutableSharedFlow()
        }
        val spyExtension = spyk(
            createTestExtension(
                bleManagerFactory = { _, _ -> bleManager },
                karooSystemFactory = { karooSystems.removeFirst() },
                leaseIdGenerator = { leaseIds.removeFirst() },
            ),
        )
        every { spyExtension.applicationContext } returns mockk(relaxed = true)
        val firstEmitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
        val secondEmitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
        val firstCancelSlot = slot<() -> Unit>()
        val secondCancelSlot = slot<() -> Unit>()
        every { firstEmitter.setCancellable(capture(firstCancelSlot)) } returns Unit
        every { secondEmitter.setCancellable(capture(secondCancelSlot)) } returns Unit

        // when
        spyExtension.connectDevice("piko-11:22:33:44:55:66", firstEmitter)
        spyExtension.connectDevice("piko-11:22:33:44:55:66", secondEmitter)

        // then
        verify(exactly = 1) {
            karooSystem1.dispatch(RequestBluetooth("karoo-lupine-piko:piko-11:22:33:44:55:66:1"))
        }
        verify(exactly = 1) {
            karooSystem2.dispatch(RequestBluetooth("karoo-lupine-piko:piko-11:22:33:44:55:66:2"))
        }

        // when
        firstCancelSlot.captured()

        // then
        verifyOrder {
            karooSystem1.dispatch(ReleaseBluetooth("karoo-lupine-piko:piko-11:22:33:44:55:66:1"))
            karooSystem1.disconnect()
        }
        verify(exactly = 0) { karooSystem2.dispatch(ofType<ReleaseBluetooth>()) }
        verify(exactly = 0) { karooSystem2.disconnect() }
    }

    should("not request Bluetooth lease on connectDevice when uid has no valid MAC address") {
        // given
        val karooSystem = mockk<KarooSystemService>(relaxed = true)
        val extensionWithKaroo = createTestExtension(karooSystem = karooSystem)
        val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)

        // when
        extensionWithKaroo.connectDevice("invalid-uid", emitter)

        // then
        verify(exactly = 0) { karooSystem.connect(any()) }
        verify(exactly = 0) { karooSystem.dispatch(ofType<RequestBluetooth>()) }
    }

    should("not request Bluetooth lease on connectDevice when Karoo system fails to connect") {
        // given
        val karooSystem = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers {
                firstArg<(Boolean) -> Unit>().invoke(false)
            }
        }
        val bleManager = mockk<LupineBleManager>(relaxed = true) {
            every { connectionState } returns MutableStateFlow(BleConnectionState.DISCONNECTED)
            every { notificationsEnabled } returns MutableSharedFlow()
            every { incomingData } returns MutableSharedFlow()
        }
        val spyExtension = spyk(
            createTestExtension(
                bleManagerFactory = { _, _ -> bleManager },
                karooSystem = karooSystem,
            ),
        )
        every { spyExtension.applicationContext } returns mockk(relaxed = true)
        val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
        val cancelSlot = slot<() -> Unit>()
        every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

        // when
        spyExtension.connectDevice("piko-11:22:33:44:55:66", emitter)
        cancelSlot.captured()

        // then
        verify(exactly = 0) { karooSystem.dispatch(ofType<RequestBluetooth>()) }
        verify(exactly = 0) { karooSystem.dispatch(ofType<ReleaseBluetooth>()) }
        verify(exactly = 1) { karooSystem.disconnect() }
    }

    should("not request Bluetooth lease on connectDevice when connect callback fires after cancellation") {
        // given
        val connectCallbackSlot = slot<(Boolean) -> Unit>()
        val karooSystem = mockk<KarooSystemService>(relaxed = true) {
            every { connect(capture(connectCallbackSlot)) } returns Unit
        }
        val bleManager = mockk<LupineBleManager>(relaxed = true) {
            every { connectionState } returns MutableStateFlow(BleConnectionState.DISCONNECTED)
            every { notificationsEnabled } returns MutableSharedFlow()
            every { incomingData } returns MutableSharedFlow()
        }
        val spyExtension = spyk(
            createTestExtension(
                bleManagerFactory = { _, _ -> bleManager },
                karooSystem = karooSystem,
            ),
        )
        every { spyExtension.applicationContext } returns mockk(relaxed = true)
        val emitter = mockk<Emitter<DeviceEvent>>(relaxed = true)
        val cancelSlot = slot<() -> Unit>()
        every { emitter.setCancellable(capture(cancelSlot)) } returns Unit

        // when
        spyExtension.connectDevice("piko-11:22:33:44:55:66", emitter)
        cancelSlot.captured()
        connectCallbackSlot.captured(true)

        // then
        verify(exactly = 0) { karooSystem.dispatch(ofType<RequestBluetooth>()) }
        verify(exactly = 0) { karooSystem.dispatch(ofType<ReleaseBluetooth>()) }
    }
})
