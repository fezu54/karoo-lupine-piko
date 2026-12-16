package org.happycode.karoo.lupinepiko.application

import kotlinx.coroutines.flow.Flow
import org.happycode.karoo.lupinepiko.domain.RideStatus

interface RideMotionProvider {
    val rideStatus: Flow<RideStatus>
    val speedKmh: Flow<Double?>
}
