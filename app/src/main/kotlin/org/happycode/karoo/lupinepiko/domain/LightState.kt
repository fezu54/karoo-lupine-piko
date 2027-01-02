package org.happycode.karoo.lupinepiko.domain

data class LightState(
    val currentMode: LightMode = LightMode.OFF,
    val previousBrightMode: LightMode = LightMode.OFF,
    val isConnected: Boolean = false,
    val telemetry: LightTelemetry? = null,
    val model: LupineModel? = telemetry?.model,
) {
    val isDimmedForOncoming: Boolean
        get() = currentMode == LightMode.DIMMED || currentMode == LightMode.DIFFUSE

    val isHighBeamOnNanoAf: Boolean
        get() = isConnected && currentMode.isBright && model == LupineModel.NANO_AF

    fun nextPowerToggleMode(fallbackBrightMode: LightMode): LightMode = when {
        currentMode != LightMode.OFF -> LightMode.OFF
        model?.startsInLowBeam == true -> LightMode.DIMMED
        else -> previousBrightMode.takeIf { it.isBright } ?: fallbackBrightMode
    }
}
