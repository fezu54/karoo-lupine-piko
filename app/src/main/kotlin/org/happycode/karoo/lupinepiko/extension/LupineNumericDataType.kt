package org.happycode.karoo.lupinepiko.extension

import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.DataPoint
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.StreamState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.happycode.karoo.lupinepiko.application.LupineBleGateway
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LightTelemetry

class LupineNumericDataType(
    extension: String,
    typeId: String,
    private val gateway: LupineBleGateway,
    private val scope: CoroutineScope,
    private val valueSelector: (LightTelemetry) -> Double?,
) : DataTypeImpl(extension = extension, typeId = typeId) {

    override fun startStream(emitter: Emitter<StreamState>) {
        val job = Job(scope.coroutineContext[Job])
        val streamScope = CoroutineScope(scope.coroutineContext + job)

        streamScope.launch {
            gateway.state
                .map { it.toStreamState() }
                .distinctUntilChanged()
                .collect { emitter.onNext(it) }
        }

        emitter.setCancellable { job.cancel() }
    }

    private fun LightState.toStreamState(): StreamState {
        val currentTelemetry = telemetry
        if (!isConnected || currentTelemetry == null) {
            return StreamState.Searching
        }
        return valueSelector(currentTelemetry)?.let { value ->
            StreamState.Streaming(
                DataPoint(
                    dataTypeId = dataTypeId,
                    values = mapOf(DataType.Field.SINGLE to value),
                ),
            )
        } ?: StreamState.NotAvailable
    }

    companion object {
        const val TYPE_BATTERY_VOLTAGE = "lupine-battery-voltage"
        const val TYPE_CONSUMED_CAPACITY = "lupine-consumed-capacity"
        const val TYPE_LED_POWER = "lupine-led-power"
        const val TYPE_LAMP_TEMPERATURE = "lupine-lamp-temperature"
    }
}
