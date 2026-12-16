package org.happycode.karoo.lupinepiko.extension

import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.OnStreamState
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.StreamState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.happycode.karoo.lupinepiko.application.RideMotionProvider
import org.happycode.karoo.lupinepiko.domain.RideStatus

internal interface KarooMotionClient {
    fun connect(onConnected: (Boolean) -> Unit)

    fun disconnect()

    fun observeRideState(onEvent: (RideState) -> Unit): String

    fun observeSpeedStream(onEvent: (OnStreamState) -> Unit): String

    fun removeConsumer(consumerId: String)
}

internal class DefaultKarooMotionClient(
    private val karooSystem: KarooSystemService,
) : KarooMotionClient {
    override fun connect(onConnected: (Boolean) -> Unit) = karooSystem.connect(onConnected)

    override fun disconnect() = karooSystem.disconnect()

    override fun observeRideState(onEvent: (RideState) -> Unit): String =
        karooSystem.addConsumer<RideState> { event -> onEvent(event) }

    override fun observeSpeedStream(onEvent: (OnStreamState) -> Unit): String =
        karooSystem.addConsumer(OnStreamState.StartStreaming(DataType.Type.SPEED)) { event: OnStreamState ->
            onEvent(event)
        }

    override fun removeConsumer(consumerId: String) = karooSystem.removeConsumer(consumerId)
}

open class KarooRideMotionProvider internal constructor(
    private val client: KarooMotionClient,
) : RideMotionProvider {

    constructor(karooSystem: KarooSystemService) : this(DefaultKarooMotionClient(karooSystem))

    private val _rideStatus = MutableStateFlow(RideStatus.IDLE)
    override val rideStatus: StateFlow<RideStatus> = _rideStatus.asStateFlow()

    private val _speedKmh = MutableStateFlow<Double?>(null)
    override val speedKmh: StateFlow<Double?> = _speedKmh.asStateFlow()

    @Volatile
    private var started = false
    private var rideStateConsumerId: String? = null
    private var speedConsumerId: String? = null

    @Synchronized
    open fun start() {
        if (started) return
        started = true
        client.connect { isConnected ->
            onConnectionUpdated(isConnected)
        }
    }

    @Synchronized
    open fun stop() {
        if (!started) return
        started = false
        unregisterConsumers()
        client.disconnect()
        resetState()
    }

    @Synchronized
    private fun onConnectionUpdated(isConnected: Boolean) {
        if (!started) return
        if (isConnected) {
            registerConsumers()
        } else {
            unregisterConsumers()
            resetState()
        }
    }

    private fun registerConsumers() {
        if (rideStateConsumerId == null) {
            rideStateConsumerId = client.observeRideState { rideState ->
                _rideStatus.value = rideState.toRideStatus()
            }
        }
        if (speedConsumerId == null) {
            speedConsumerId = client.observeSpeedStream { event ->
                _speedKmh.value = event.state.toSpeedKmh()
            }
        }
    }

    private fun unregisterConsumers() {
        rideStateConsumerId?.let { id ->
            client.removeConsumer(id)
            rideStateConsumerId = null
        }
        speedConsumerId?.let { id ->
            client.removeConsumer(id)
            speedConsumerId = null
        }
    }

    private fun resetState() {
        _rideStatus.value = RideStatus.IDLE
        _speedKmh.value = null
    }

    companion object {
        const val MPS_TO_KMH = 3.6
    }
}

internal fun RideState.toRideStatus(): RideStatus = when (this) {
    is RideState.Idle -> RideStatus.IDLE
    is RideState.Recording -> RideStatus.RECORDING
    is RideState.Paused -> RideStatus.PAUSED
}

internal fun StreamState.toSpeedKmh(): Double? = when (this) {
    is StreamState.Streaming -> {
        val speedMps = dataPoint.values[DataType.Field.SINGLE] ?: dataPoint.singleValue
        speedMps?.let { (it * KarooRideMotionProvider.MPS_TO_KMH).coerceAtLeast(0.0) }
    }
    else -> null
}
