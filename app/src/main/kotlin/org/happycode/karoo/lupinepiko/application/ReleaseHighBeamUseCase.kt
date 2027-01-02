package org.happycode.karoo.lupinepiko.application

import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState

class ReleaseHighBeamUseCase(
    private val gateway: LupineBleGateway,
) {
    suspend operator fun invoke(): Result<LightState>? =
        gateway.state.value
            .takeIf { it.isHighBeamOnNanoAf }
            ?.let { gateway.applyMode(LightMode.DIMMED) }
}
