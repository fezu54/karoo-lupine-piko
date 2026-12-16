package org.happycode.karoo.lupinepiko.domain

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe

class RideMotionStateTest : ShouldSpec({

    context("AutoDimDelay") {
        should("expose expected seconds millis and default delay when queried") {
            // then
            AutoDimDelay.SECONDS_5.seconds shouldBe 5
            AutoDimDelay.SECONDS_5.millis shouldBe 5_000L
            AutoDimDelay.SECONDS_10.seconds shouldBe 10
            AutoDimDelay.SECONDS_10.millis shouldBe 10_000L
            AutoDimDelay.SECONDS_15.seconds shouldBe 15
            AutoDimDelay.SECONDS_15.millis shouldBe 15_000L
            AutoDimDelay.SECONDS_30.seconds shouldBe 30
            AutoDimDelay.SECONDS_30.millis shouldBe 30_000L
            AutoDimDelay.DEFAULT shouldBe AutoDimDelay.SECONDS_10
        }
    }

    context("RideMotionSnapshot") {
        should("report active ride only for recording and paused states") {
            // then
            RideMotionSnapshot(rideStatus = RideStatus.IDLE).isActiveRide shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING).isActiveRide shouldBe true
            RideMotionSnapshot(rideStatus = RideStatus.PAUSED).isActiveRide shouldBe true
        }

        should("report stationary only when paused or recording within stopped threshold") {
            // then
            RideMotionSnapshot(rideStatus = RideStatus.IDLE, speedKmh = 0.0).isStationary() shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.PAUSED, speedKmh = null).isStationary() shouldBe true
            RideMotionSnapshot(rideStatus = RideStatus.PAUSED, speedKmh = 5.0).isStationary() shouldBe true
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = 0.0).isStationary() shouldBe true
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = 0.5).isStationary() shouldBe true
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = 0.6).isStationary() shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = 1.5).isStationary() shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = 10.0).isStationary() shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = null).isStationary() shouldBe false
        }

        should("report moving only when recording above resume threshold") {
            // then
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = 3.1).isMoving() shouldBe true
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = 3.0).isMoving() shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = 1.5).isMoving() shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.RECORDING, speedKmh = null).isMoving() shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.PAUSED, speedKmh = 12.0).isMoving() shouldBe false
            RideMotionSnapshot(rideStatus = RideStatus.IDLE, speedKmh = 12.0).isMoving() shouldBe false
        }
    }
})
