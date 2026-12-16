package org.happycode.karoo.lupinepiko.domain

enum class RideStatus {
    IDLE,
    RECORDING,
    PAUSED,
}

data class RideMotionSnapshot(
    val rideStatus: RideStatus = RideStatus.IDLE,
    val speedKmh: Double? = null,
) {
    val isActiveRide: Boolean
        get() = rideStatus != RideStatus.IDLE

    fun isStationary(stoppedThresholdKmh: Double = DEFAULT_STOPPED_THRESHOLD_KMH): Boolean = when (rideStatus) {
        RideStatus.IDLE -> false
        RideStatus.PAUSED -> true
        RideStatus.RECORDING -> speedKmh != null && speedKmh <= stoppedThresholdKmh
    }

    fun isMoving(resumeThresholdKmh: Double = DEFAULT_RESUME_THRESHOLD_KMH): Boolean =
        rideStatus == RideStatus.RECORDING && speedKmh != null && speedKmh > resumeThresholdKmh

    companion object {
        const val DEFAULT_STOPPED_THRESHOLD_KMH = 0.5
        const val DEFAULT_RESUME_THRESHOLD_KMH = 3.0
    }
}
