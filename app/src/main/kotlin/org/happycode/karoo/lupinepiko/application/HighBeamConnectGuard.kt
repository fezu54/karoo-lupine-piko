package org.happycode.karoo.lupinepiko.application

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class HighBeamConnectGuard(
    private val gateway: LupineBleGateway,
    private val releaseHighBeam: ReleaseHighBeamUseCase = ReleaseHighBeamUseCase(gateway),
    private val onReleaseFailed: (Throwable) -> Unit = {},
) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        gateway.state
            .map { it.isConnected }
            .distinctUntilChanged()
            .collectLatest { isConnected ->
                if (!isConnected) {
                    return@collectLatest
                }
                gateway.state.first { it.telemetry != null }
                releaseHighBeam()?.onFailure(onReleaseFailed)
            }
    }
}
