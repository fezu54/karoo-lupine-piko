package org.happycode.karoo.lupinepiko.application

import org.happycode.karoo.lupinepiko.domain.LightMode

class ReleaseHighBeamUseCase(
    private val gateway: LupineBleGateway,
) {
    suspend operator fun invoke() {
        gateway.state.value
            .takeIf { it.isHighBeamOnNanoAf }
            ?.let { gateway.applyMode(LightMode.DIMMED) }
    }
}
