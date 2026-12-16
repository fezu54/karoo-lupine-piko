package org.happycode.karoo.lupinepiko.application

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.happycode.karoo.lupinepiko.domain.AutoDimDelay
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.QuickDimConfig
import org.happycode.karoo.lupinepiko.domain.RideMotionSnapshot
import org.happycode.karoo.lupinepiko.domain.RideStatus

class AutoDimController(
    private val gateway: LupineBleGateway,
    private val configRepository: LightConfigRepository,
    private val rideMotionProvider: RideMotionProvider,
) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        val timerExpired = Channel<Long>(Channel.CONFLATED)
        val session = Session(scope = this, onTimerExpired = { generation -> timerExpired.trySend(generation) })
        val motionFlow = combine(
            rideMotionProvider.rideStatus,
            rideMotionProvider.speedKmh,
        ) { status, speed ->
            RideMotionSnapshot(rideStatus = status, speedKmh = speed)
        }.distinctUntilChanged()

        merge(
            motionFlow.map { Event.MotionChanged(it) },
            configRepository.config.map { Event.ConfigChanged(it) },
            gateway.state.map { Event.LightStateChanged(it) },
            timerExpired.receiveAsFlow().map { Event.TimerExpired(it) },
        ).collect { event ->
            when (event) {
                is Event.MotionChanged -> session.handleMotion(event.snapshot)
                is Event.ConfigChanged -> session.handleConfig(event.config)
                is Event.LightStateChanged -> session.handleLightState(event.lightState)
                is Event.TimerExpired -> session.applyAutoDim(event.generation)
            }
        }
    }

    private sealed interface Event {
        data class MotionChanged(val snapshot: RideMotionSnapshot) : Event
        data class ConfigChanged(val config: QuickDimConfig) : Event
        data class LightStateChanged(val lightState: LightState) : Event
        data class TimerExpired(val generation: Long) : Event
    }

    private inner class Session(
        private val scope: CoroutineScope,
        private val onTimerExpired: (Long) -> Unit,
    ) {
        private var lastMotion = RideMotionSnapshot()
        private var previousRideStatus = RideStatus.IDLE
        private var lastConfig = configRepository.config.value
        private var lastLightState = gateway.state.value
        private var autoDimmedMode: LightMode? = null
        private var dimmedDuringCurrentStop = false
        private var isApplyingAutoTransition = false
        private var stationaryTimerJob: Job? = null
        private var activeDelay: AutoDimDelay? = null
        private var timerGeneration = 0L

        suspend fun handleMotion(snapshot: RideMotionSnapshot) {
            val rideResumed = previousRideStatus == RideStatus.PAUSED &&
                snapshot.rideStatus == RideStatus.RECORDING
            previousRideStatus = snapshot.rideStatus
            lastMotion = snapshot

            when {
                !snapshot.isActiveRide -> resetAll()
                autoDimmedMode != null && (snapshot.isMoving() || rideResumed) -> {
                    dimmedDuringCurrentStop = false
                    restorePreviousBrightMode()
                    syncStationaryTimer()
                }
                !snapshot.isStationary() -> {
                    cancelStationaryTimer()
                    if (autoDimmedMode == null) {
                        dimmedDuringCurrentStop = false
                    }
                }
                else -> syncStationaryTimer()
            }
        }

        fun handleConfig(config: QuickDimConfig) {
            val delayChanged = lastConfig.autoDimDelay != config.autoDimDelay
            lastConfig = config

            if (!config.autoDimEnabled) {
                resetAll()
                return
            }
            if (delayChanged && stationaryTimerJob?.isActive == true) {
                cancelStationaryTimer()
            }
            syncStationaryTimer()
        }

        fun handleLightState(lightState: LightState) {
            lastLightState = lightState
            if (isApplyingAutoTransition) return

            when {
                !lightState.isConnected -> {
                    cancelStationaryTimer()
                    autoDimmedMode = null
                }
                autoDimmedMode != null && lightState.currentMode != autoDimmedMode -> {
                    // Rider manually changed mode while auto-dimmed; keep stop suppressed until riding resumes.
                    autoDimmedMode = null
                }
                !lightState.currentMode.isBright -> cancelStationaryTimer()
                else -> syncStationaryTimer()
            }
        }

        suspend fun applyAutoDim(generation: Long) {
            if (generation != timerGeneration) return
            stationaryTimerJob = null
            activeDelay = null
            if (!canAutoDimNow()) return

            val targetDimmed = lastConfig.dimmedMode
            applyAutoMode(targetDimmed).onSuccess {
                autoDimmedMode = targetDimmed
                dimmedDuringCurrentStop = true
            }
        }

        private fun syncStationaryTimer() {
            if (!canAutoDimNow() || autoDimmedMode != null || dimmedDuringCurrentStop) {
                cancelStationaryTimer()
                return
            }
            if (stationaryTimerJob?.isActive == true && activeDelay == lastConfig.autoDimDelay) {
                return
            }

            cancelStationaryTimer()
            val delayToUse = lastConfig.autoDimDelay
            val generation = ++timerGeneration
            activeDelay = delayToUse
            stationaryTimerJob = scope.launch {
                delay(delayToUse.millis)
                onTimerExpired(generation)
            }
        }

        private fun canAutoDimNow(): Boolean =
            lastConfig.autoDimEnabled &&
                lastMotion.isStationary() &&
                lastLightState.isConnected &&
                lastLightState.currentMode.isBright &&
                lastLightState.currentMode != lastConfig.dimmedMode

        private suspend fun restorePreviousBrightMode() {
            val expectedDimmed = autoDimmedMode ?: return
            val canRestore = lastConfig.autoDimEnabled &&
                lastLightState.isConnected &&
                lastLightState.currentMode == expectedDimmed

            if (!canRestore) {
                autoDimmedMode = null
                return
            }

            val restoreTarget = lastLightState.previousBrightMode
                .takeIf { it.isBright }
                ?: lastConfig.highBeamMode
            applyAutoMode(restoreTarget).onSuccess {
                autoDimmedMode = null
            }
        }

        private suspend fun applyAutoMode(mode: LightMode): Result<LightState> {
            isApplyingAutoTransition = true
            return try {
                gateway.applyMode(mode)
            } finally {
                isApplyingAutoTransition = false
                lastLightState = gateway.state.value
            }
        }

        private fun resetAll() {
            cancelStationaryTimer()
            autoDimmedMode = null
            dimmedDuringCurrentStop = false
        }

        private fun cancelStationaryTimer() {
            timerGeneration++
            stationaryTimerJob?.cancel()
            stationaryTimerJob = null
            activeDelay = null
        }
    }
}
