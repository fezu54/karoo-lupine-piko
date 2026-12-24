package org.happycode.karoo.lupinepiko.application

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class HighBeamConnectGuard(
    private val gateway: LupineBleGateway,
    private val releaseHighBeam: ReleaseHighBeamUseCase = ReleaseHighBeamUseCase(gateway),
) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        var checkedThisConnection = false
        gateway.state.collect { state ->
            when {
                !state.isConnected -> checkedThisConnection = false
                state.telemetry != null && !checkedThisConnection -> {
                    checkedThisConnection = true
                    releaseHighBeam()
                }
            }
        }
    }
}
