package org.happycode.karoo.lupinepiko.extension

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.annotation.RequiresPermission
import androidx.core.content.getSystemService
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.extension.KarooExtension
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.ConnectionStatus
import io.hammerhead.karooext.models.Device
import io.hammerhead.karooext.models.DeviceEvent
import io.hammerhead.karooext.models.OnConnectionStatus
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.happycode.karoo.lupinepiko.BuildConfig
import org.happycode.karoo.lupinepiko.adapters.ble.DefaultLupineBleGateway
import org.happycode.karoo.lupinepiko.adapters.ble.LupineBleManager
import org.happycode.karoo.lupinepiko.adapters.ble.LupinePacketCodec
import org.happycode.karoo.lupinepiko.application.AutoDimController
import org.happycode.karoo.lupinepiko.application.BatteryAlertDispatcher
import org.happycode.karoo.lupinepiko.application.CycleLightModeUseCase
import org.happycode.karoo.lupinepiko.application.HighBeamConnectGuard
import org.happycode.karoo.lupinepiko.application.LightConfigRepository
import org.happycode.karoo.lupinepiko.application.MonitorBatteryAlertsUseCase
import org.happycode.karoo.lupinepiko.application.QuickDimToggleUseCase
import org.happycode.karoo.lupinepiko.application.ReleaseHighBeamUseCase
import org.happycode.karoo.lupinepiko.application.TogglePowerUseCase
import org.happycode.karoo.lupinepiko.domain.BleConnectionState
import org.happycode.karoo.lupinepiko.domain.LupineModel
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

class LupinePikoExtension(
    private val defaultScope: CoroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob()),
    private val scanSettingsFactory: () -> ScanSettings = {
        ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
    },
    private val bluetoothStateFlowFactory: (Context) -> Flow<Boolean> = { it.bluetoothStateFlow() },
    private val bleManagerFactory: (String, CoroutineScope) -> LupineBleManager = { address, scope ->
        LupineBleManager(address = address, scope = scope)
    },
    private val gateway: DefaultLupineBleGateway = LupineServiceRegistry.gateway,
    private val quickDimToggleUseCase: QuickDimToggleUseCase = LupineServiceRegistry.quickDimToggle,
    private val cycleLightModeUseCase: CycleLightModeUseCase = LupineServiceRegistry.cycleLightMode,
    private val togglePowerUseCase: TogglePowerUseCase = LupineServiceRegistry.togglePower,
    private val releaseHighBeamUseCase: ReleaseHighBeamUseCase = LupineServiceRegistry.releaseHighBeam,
    private val statusPollIntervalMs: Long = DEFAULT_STATUS_POLL_INTERVAL_MS,
    private val telemetryTimeoutMs: Long = DEFAULT_TELEMETRY_TIMEOUT_MS,
    private val batteryAlertDispatcher: BatteryAlertDispatcher = KarooBatteryAlertDispatcher(),
    private val configRepository: LightConfigRepository = LupineServiceRegistry.configRepository,
    private val rideMotionProviderFactory: (Context) -> KarooRideMotionProvider = { context ->
        KarooRideMotionProvider(KarooSystemService(context))
    },
    private val karooSystemFactory: (Context) -> KarooSystemService = ::KarooSystemService,
    private val leaseIdGenerator: () -> String = { UUID.randomUUID().toString() },
) : KarooExtension(extension = EXTENSION_ID, version = BuildConfig.VERSION_NAME) {

    @Volatile
    private var activeConnectionToken: Any? = null
    private var autoDimObserverJob: Job? = null
    private var autoDimJob: Job? = null
    private var highBeamGuardJob: Job? = null
    private var rideMotionProvider: KarooRideMotionProvider? = null

    override val types: List<DataTypeImpl> by lazy {
        listOf(
            LupineGraphicalDataType(
                extension = extension,
                typeId = LupineGraphicalDataType.TYPE_LIGHT_CONTROL,
                gateway = gateway,
                scope = defaultScope,
                renderer = LupineControlRemoteViewsRenderer(),
            ),
            LupineGraphicalDataType(
                extension = extension,
                typeId = LupineGraphicalDataType.TYPE_BRIGHTNESS_BAR,
                gateway = gateway,
                scope = defaultScope,
                renderer = LupineBrightnessBarRemoteViewsRenderer(),
            ),
            LupineNumericDataType(
                extension = extension,
                typeId = LupineNumericDataType.TYPE_BATTERY_VOLTAGE,
                gateway = gateway,
                scope = defaultScope,
                decimals = 2,
                valueSelector = { it.batteryVoltage },
            ),
            LupineNumericDataType(
                extension = extension,
                typeId = LupineNumericDataType.TYPE_CONSUMED_CAPACITY,
                gateway = gateway,
                scope = defaultScope,
                decimals = 2,
                valueSelector = { it.consumedAh },
            ),
            LupineNumericDataType(
                extension = extension,
                typeId = LupineNumericDataType.TYPE_LED_POWER,
                gateway = gateway,
                scope = defaultScope,
                decimals = 1,
                valueSelector = { it.estimatedPowerWatts },
            ),
            LupineNumericDataType(
                extension = extension,
                typeId = LupineNumericDataType.TYPE_LAMP_TEMPERATURE,
                gateway = gateway,
                scope = defaultScope,
                decimals = 0,
                valueSelector = { it.validTemperatureCelsius },
            ),
        )
    }

    override fun onCreate() {
        super.onCreate()
        applicationContext?.let { LupineServiceRegistry.initialize(it) }
        (batteryAlertDispatcher as? KarooBatteryAlertDispatcher)?.connect(this)
        if (Timber.treeCount == 0) {
            Timber.plant(Timber.DebugTree())
        }
        startAutoDimObserver()
        highBeamGuardJob = HighBeamConnectGuard(
            gateway = gateway,
            releaseHighBeam = releaseHighBeamUseCase,
            onReleaseFailed = ::logHighBeamReleaseFailure,
        ).start(defaultScope)
    }

    override fun onDestroy() {
        autoDimObserverJob?.cancel()
        autoDimObserverJob = null
        highBeamGuardJob?.cancel()
        highBeamGuardJob = null
        stopAutoDim()
        (batteryAlertDispatcher as? KarooBatteryAlertDispatcher)?.disconnect()
        releaseHighBeamThen { defaultScope.cancel() }
        super.onDestroy()
    }

    private fun releaseHighBeamThen(cleanUp: () -> Unit) {
        when {
            !gateway.state.value.isHighBeamOnNanoAf || !defaultScope.isActive -> cleanUp()
            else -> defaultScope.launch {
                try {
                    withTimeoutOrNull(HIGH_BEAM_RELEASE_TIMEOUT_MS.milliseconds) {
                        releaseHighBeamUseCase()?.onFailure(::logHighBeamReleaseFailure)
                    }
                } finally {
                    cleanUp()
                }
            }
        }
    }

    private fun logHighBeamReleaseFailure(error: Throwable) {
        Timber.tag(TAG).w(error, "Switching the Nano AF to low beam failed")
    }

    private fun startAutoDimObserver() {
        autoDimObserverJob?.cancel()
        autoDimObserverJob = defaultScope.launch {
            configRepository.config
                .map { it.autoDimEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (enabled) startAutoDim() else stopAutoDim()
                }
        }
    }

    private fun startAutoDim() {
        val provider = rideMotionProvider
            ?: rideMotionProviderFactory(applicationContext ?: this).also { rideMotionProvider = it }
        provider.start()
        if (autoDimJob?.isActive != true) {
            autoDimJob = AutoDimController(
                gateway,
                configRepository,
                rideMotionProvider = provider,
            ).start(defaultScope)
        }
    }

    private fun stopAutoDim() {
        autoDimJob?.cancel()
        autoDimJob = null
        rideMotionProvider?.stop()
    }

    private fun acquireBluetoothLease(scopeKey: String): Pair<KarooSystemService, KarooBluetoothLease> {
        val karooSystem = karooSystemFactory(applicationContext ?: this)
        val lease = KarooBluetoothLease(
            karooSystem = karooSystem,
            resourceId = "$extension:$scopeKey:${leaseIdGenerator()}",
        )
        lease.acquire()
        return karooSystem to lease
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT])
    override fun startScan(emitter: Emitter<Device>) {
        Timber.tag(TAG).d("startScan() called")
        val job = Job(defaultScope.coroutineContext[Job])
        val scope = CoroutineScope(defaultScope.coroutineContext + job)

        val hasScanPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }

        if (!hasScanPermission) {
            Timber.tag(TAG).e("startScan() failed: Missing BLUETOOTH_SCAN or ACCESS_FINE_LOCATION permission")
            emitter.setCancellable { job.cancel() }
            return
        }

        val (scanKarooSystem, bluetoothLease) = acquireBluetoothLease("scan")

        val callback = object : ScanCallback() {
            @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val hasConnectPermission =
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                if (!hasConnectPermission) {
                    Timber.tag(TAG).w("onScanResult(): Ignored result due to missing BLUETOOTH_CONNECT permission")
                    return
                }

                val deviceAddress = result.device.address
                val name = result.device.name ?: result.scanRecord?.deviceName
                val hasLupineService = result.scanRecord?.serviceUuids?.any { parcelUuid ->
                    parcelUuid == ParcelUuid(UUID.fromString(LupinePacketCodec.SERVICE_LUPINE_UUID))
                } == true

                val displayName = when {
                    name?.let { isLupineDeviceName(it) } == true -> name
                    hasLupineService -> name ?: DEFAULT_DISPLAY_NAME
                    else -> null
                }

                displayName?.let { matchedName ->
                    Timber.tag(TAG).i("Matched Lupine Piko: address=%s, name=%s", deviceAddress, matchedName)
                    emitter.onNext(
                        Device(
                            extension = extension,
                            uid = "$UID_PREFIX${deviceAddress.uppercase()}",
                            dataTypes = types.map { it.dataTypeId },
                            displayName = matchedName,
                        )
                    )
                }
            }

            override fun onScanFailed(errorCode: Int) {
                Timber.tag(TAG).e("onScanFailed() called with error code: %d", errorCode)
            }
        }

        val filters = emptyList<ScanFilter>()
        val settings = scanSettingsFactory()
        val bluetoothManager = getSystemService<BluetoothManager>()
        var activeScanner: BluetoothLeScanner? = null

        fun stopActiveScan() {
            activeScanner?.let { scanner ->
                runCatching { scanner.stopScan(callback) }
                activeScanner = null
            }
        }

        fun startLeScan(scanner: BluetoothLeScanner) {
            Timber.tag(TAG).d("startScan(): Bluetooth adapter is ON, starting LE scan")
            runCatching { scanner.startScan(filters, settings, callback) }
                .onSuccess { activeScanner = scanner }
                .onFailure { e -> Timber.tag(TAG).e(e, "startScan(): Failed to start LE scan") }
        }

        scope.launch {
            bluetoothStateFlowFactory(this@LupinePikoExtension)
                .distinctUntilChanged()
                .collect { isEnabled ->
                    val scanner = bluetoothManager?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
                    when {
                        !isEnabled -> {
                            Timber.tag(TAG).w("startScan(): Bluetooth adapter is disabled, pausing scan")
                            stopActiveScan()
                        }
                        scanner == null -> {
                            Timber.tag(TAG).w("startScan(): Bluetooth enabled reported, but scanner is not yet available")
                        }
                        activeScanner == null -> {
                            startLeScan(scanner)
                        }
                    }
                }
        }

        emitter.setCancellable {
            Timber.tag(TAG).d("startScan(): Scan cancelled / stopped")
            job.cancel()
            val canStop =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
            if (canStop) {
                stopActiveScan()
            }
            bluetoothLease.release()
            scanKarooSystem.disconnect()
        }
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN])
    override fun connectDevice(uid: String, emitter: Emitter<DeviceEvent>) {
        Timber.tag(TAG).d("connectDevice() called for uid=%s", uid)
        val address = extractMacAddress(uid) ?: run {
            Timber.tag(TAG).w("connectDevice(): could not extract MAC address from uid=%s", uid)
            emitter.setCancellable {}
            return
        }

        val (connectionKarooSystem, bluetoothLease) = acquireBluetoothLease(uid)

        val sessionToken = Any()
        activeConnectionToken = sessionToken

        val bleManager = bleManagerFactory(address, defaultScope)
        val commandSender: suspend (ByteArray) -> Unit = { payload -> bleManager.writeCommand(payload) }
        gateway.setCommandSender(commandSender)

        val flowCollectionJob = startSessionFlows(
            bleManager = bleManager,
            sessionToken = sessionToken,
            emitter = emitter,
        )

        emitter.setCancellable {
            Timber.tag(TAG).d("connectDevice(): cancelled for uid=%s", uid)
            flowCollectionJob.cancel()
            val endSession = {
                bleManager.stop()
                bluetoothLease.release()
                connectionKarooSystem.disconnect()
                gateway.clearCommandSender(commandSender)
                if (activeConnectionToken === sessionToken) {
                    activeConnectionToken = null
                    gateway.onConnectionChanged(false)
                }
            }
            if (activeConnectionToken === sessionToken) {
                releaseHighBeamThen(endSession)
            } else {
                endSession()
            }
        }

        bleManager.start()
    }

    private fun startSessionFlows(
        bleManager: LupineBleManager,
        sessionToken: Any,
        emitter: Emitter<DeviceEvent>,
    ): Job {
        val monitorBatteryAlerts = MonitorBatteryAlertsUseCase(batteryAlertDispatcher)
        var pollJob: Job? = null
        var telemetryTimeoutJob: Job? = null

        return defaultScope.launch {
            launch {
                bleManager.connectionState.collect { state ->
                    if (state != BleConnectionState.CONNECTED) {
                        pollJob?.cancel()
                        pollJob = null
                        telemetryTimeoutJob?.cancel()
                        telemetryTimeoutJob = null
                    }
                    if (activeConnectionToken === sessionToken) {
                        gateway.onConnectionChanged(state == BleConnectionState.CONNECTED)
                    }
                    emitter.onNext(OnConnectionStatus(state.toConnectionStatus()))
                }
            }
            launch {
                bleManager.notificationsEnabled.collect {
                    pollJob?.cancel()
                    pollJob = launchStatusPolling(
                        bleManager = bleManager,
                        sessionToken = sessionToken,
                    )
                }
            }
            launch {
                bleManager.incomingData.collect { bytes ->
                    LupinePacketCodec.decodeStatus(bytes)?.let { telemetry ->
                        if (activeConnectionToken === sessionToken) {
                            gateway.onTelemetryReceived(telemetry)
                            monitorBatteryAlerts(telemetry)
                            telemetryTimeoutJob?.cancel()
                            telemetryTimeoutJob = launchTelemetryTimeout(sessionToken, telemetry.model)
                        }
                    }
                }
            }
        }
    }

    private fun CoroutineScope.launchStatusPolling(
        bleManager: LupineBleManager,
        sessionToken: Any,
    ): Job = launch {
        while (isActive && bleManager.connectionState.value == BleConnectionState.CONNECTED) {
            if (activeConnectionToken === sessionToken) {
                gateway.pollStatus().onFailure { error ->
                    Timber.tag(TAG).w(error, "Status poll failed")
                }
            }
            if (statusPollIntervalMs <= 0L) break
            awaitNextPoll()
        }
    }

    private suspend fun awaitNextPoll() {
        val intervalMs = statusPollIntervalFor(gateway.state.value.model)
        val slowerModelDetected = withTimeoutOrNull(intervalMs.milliseconds) {
            gateway.state.first { statusPollIntervalFor(it.model) > intervalMs }
        } != null
        if (slowerModelDetected) {
            awaitNextPoll()
        }
    }

    private fun statusPollIntervalFor(model: LupineModel?): Long = when (model) {
        LupineModel.NANO_AF -> maxOf(statusPollIntervalMs, NANO_STATUS_POLL_INTERVAL_MS)
        else -> statusPollIntervalMs
    }

    private fun CoroutineScope.launchTelemetryTimeout(sessionToken: Any, model: LupineModel): Job? =
        telemetryTimeoutMs.takeIf { it > 0L }?.let { baseTimeoutMs ->
            val timeoutMs = when (model) {
                LupineModel.NANO_AF -> maxOf(baseTimeoutMs, NANO_TELEMETRY_TIMEOUT_MS)
                else -> baseTimeoutMs
            }
            launch {
                delay(timeoutMs.milliseconds)
                if (activeConnectionToken === sessionToken) {
                    gateway.onTelemetryLost()
                }
            }
        }
    override fun onBonusAction(actionId: String) {
        handleAction(actionId)
    }

    fun handleAction(actionId: String) {
        defaultScope.launch {
            val result = when (actionId) {
                ACTION_TOGGLE_DIM -> quickDimToggleUseCase()
                ACTION_CYCLE_MODE -> cycleLightModeUseCase()
                ACTION_TOGGLE_POWER -> togglePowerUseCase()
                else -> {
                    Timber.tag(TAG).w("Unknown actionId: %s", actionId)
                    null
                }
            }
            result?.onFailure { error ->
                Timber.tag(TAG).w(error, "Action failed: %s", actionId)
            }
        }
    }

    private fun BleConnectionState.toConnectionStatus(): ConnectionStatus = when (this) {
        BleConnectionState.CONNECTED -> ConnectionStatus.CONNECTED
        BleConnectionState.SEARCHING -> ConnectionStatus.SEARCHING
        BleConnectionState.DISCONNECTED -> ConnectionStatus.DISCONNECTED
    }

    companion object {
        const val EXTENSION_ID = "karoo-lupine-piko"
        private const val TAG = "PIKO_SCAN"
        private const val UID_PREFIX = "piko-"
        private const val DEFAULT_DISPLAY_NAME = "Lupine Piko"
        const val HIGH_BEAM_RELEASE_TIMEOUT_MS = 1_500L

        const val ACTION_TOGGLE_DIM = "action_toggle_dim"
        const val ACTION_CYCLE_MODE = "action_cycle_mode"
        const val ACTION_TOGGLE_POWER = "action_toggle_power"
        const val DEFAULT_STATUS_POLL_INTERVAL_MS = 2_000L
        const val NANO_STATUS_POLL_INTERVAL_MS = 600_000L
        const val NANO_TELEMETRY_TIMEOUT_MS = 1_500_000L
        const val DEFAULT_TELEMETRY_TIMEOUT_MS = 10_000L

        fun isLupineDeviceName(name: String): Boolean =
            name.contains(other = "Lupine", ignoreCase = true) ||
                name.contains(other = "Piko", ignoreCase = true)

        fun extractMacAddress(uid: String): String? =
            uid.removePrefix(UID_PREFIX).takeIf { it.isNotBlank() && it != uid }
    }
}
