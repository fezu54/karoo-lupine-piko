package org.happycode.karoo.lupinepiko.adapters.ble

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.happycode.karoo.lupinepiko.application.LupineBleGateway
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry
import org.happycode.karoo.lupinepiko.domain.LupineModel
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class DefaultLupineBleGateway(
    initialState: LightState = LightState(),
    @Volatile
    private var commandSender: (suspend (ByteArray) -> Unit)? = null,
    private val buttonStepDelay: Duration = DEFAULT_BUTTON_STEP_DELAY,
) : LupineBleGateway {
    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<LightState> = _state.asStateFlow()
    private val commandMutex = Mutex()

    fun setCommandSender(sender: suspend (ByteArray) -> Unit) {
        commandSender = sender
    }

    fun clearCommandSender(expected: suspend (ByteArray) -> Unit) {
        if (commandSender === expected) {
            commandSender = null
        }
    }

    override suspend fun applyMode(mode: LightMode): Result<LightState> = sendGuarded { sender ->
        val currentState = _state.value
        val payloads = LupinePacketCodec.encodeMode(
            mode = mode,
            softwareRevision = currentState.telemetry?.softwareRevision ?: 0,
            model = currentState.model ?: LupineModel.PIKO_R_2019,
        )
        payloads.forEachIndexed { index, payload ->
            if (index > 0) {
                delay(buttonStepDelay)
            }
            sender(payload)
        }
        _state.update { current ->
            current.copy(
                currentMode = mode,
                previousBrightMode = when {
                    mode.isBright -> mode
                    current.currentMode.isBright -> current.currentMode
                    else -> current.previousBrightMode
                },
            )
        }
        _state.value
    }

    override suspend fun sendButtonSwitch(): Result<Unit> = sendGuarded { sender ->
        sender(LupinePacketCodec.encodeUpSideSwitch())
    }

    override suspend fun sendStepUp(): Result<Unit> = sendGuarded { sender ->
        sender(LupinePacketCodec.encodeUpSideStepUp())
    }

    override suspend fun sendStepDown(): Result<Unit> = sendGuarded { sender ->
        sender(LupinePacketCodec.encodeUpSideStepDown())
    }

    override suspend fun pollStatus(): Result<Unit> = sendGuarded { sender ->
        sender(LupinePacketCodec.encodeStatusPoll())
    }

    private fun requireConnectedSender(): suspend (ByteArray) -> Unit {
        check(_state.value.isConnected) { "Lupine lamp is not connected" }
        return checkNotNull(commandSender) { "BLE command sender is not attached" }
    }

    private suspend fun <T> sendGuarded(
        block: suspend (suspend (ByteArray) -> Unit) -> T,
    ): Result<T> = runCatching {
        val sender = requireConnectedSender()
        commandMutex.withLock { block(sender) }
    }.onFailure { error ->
        if (error is CancellationException) throw error
    }

    override fun onConnectionChanged(isConnected: Boolean) {
        _state.update { current ->
            current.copy(
                isConnected = isConnected,
                telemetry = if (isConnected) current.telemetry else null,
                model = if (isConnected) current.model else null,
            )
        }
    }

    override fun onTelemetryReceived(telemetry: LightTelemetry) {
        _state.update { current ->
            current.copy(
                isConnected = true,
                telemetry = telemetry,
                model = telemetry.model,
                currentMode = reportedMode(telemetry = telemetry, currentMode = current.currentMode),
                previousBrightMode = when {
                    telemetry.isLampOff && current.currentMode.isBright -> current.currentMode
                    else -> current.previousBrightMode
                },
            )
        }
    }

    override fun onTelemetryLost() {
        _state.update { current ->
            current.copy(telemetry = null)
        }
    }

    private fun reportedMode(telemetry: LightTelemetry, currentMode: LightMode): LightMode = when {
        telemetry.isLampOff -> LightMode.OFF
        telemetry.model != LupineModel.NANO_AF -> currentMode
        telemetry.isHighBeamActive -> currentMode.takeIf { it.isBright } ?: LightMode.HIGH
        else -> currentMode.takeIf { it != LightMode.OFF && !it.isBright } ?: LightMode.DIMMED
    }

    private companion object {
        val DEFAULT_BUTTON_STEP_DELAY: Duration = 500.milliseconds
    }
}
