package org.happycode.karoo.lupinepiko.application

import org.happycode.karoo.lupinepiko.domain.LightState

class TogglePowerUseCase(
    private val gateway: LupineBleGateway,
    private val configRepository: LightConfigRepository,
) {
    suspend operator fun invoke(): Result<LightState> = gateway.applyMode(
        gateway.state.value.nextPowerToggleMode(
            fallbackBrightMode = configRepository.config.value.highBeamMode,
        ),
    )
}
