package org.happycode.karoo.lupinepiko.application

import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.LupineModel

class QuickDimToggleUseCase(
    private val gateway: LupineBleGateway,
    private val configRepository: LightConfigRepository,
) {
    suspend operator fun invoke(): Result<LightState> {
        val currentState = gateway.state.value
        val config = configRepository.config.value

        val targetMode = when {
            currentState.currentMode == LightMode.OFF && currentState.telemetry?.model == LupineModel.NANO_AF ->
                LightMode.DIMMED
            currentState.currentMode == LightMode.OFF -> config.highBeamMode
            currentState.currentMode == config.dimmedMode || currentState.isDimmedForOncoming ->
                currentState.previousBrightMode.takeIf { it.isBright } ?: config.highBeamMode
            else -> config.dimmedMode
        }

        return gateway.applyMode(targetMode)
    }
}
