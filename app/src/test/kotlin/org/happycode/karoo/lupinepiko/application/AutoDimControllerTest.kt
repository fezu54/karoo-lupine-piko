package org.happycode.karoo.lupinepiko.application

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.happycode.karoo.lupinepiko.adapters.ble.DefaultLupineBleGateway
import org.happycode.karoo.lupinepiko.adapters.storage.SharedPrefsLightConfigRepository
import org.happycode.karoo.lupinepiko.domain.AutoDimDelay
import org.happycode.karoo.lupinepiko.domain.LightMode
import org.happycode.karoo.lupinepiko.domain.LightState
import org.happycode.karoo.lupinepiko.domain.QuickDimConfig
import org.happycode.karoo.lupinepiko.domain.RideStatus

@OptIn(ExperimentalCoroutinesApi::class)
class AutoDimControllerTest : ShouldSpec({

    class FakeRideMotionProvider(
        initialRideStatus: RideStatus = RideStatus.IDLE,
        initialSpeedKmh: Double? = null,
    ) : RideMotionProvider {
        val rideStatusFlow = MutableStateFlow(initialRideStatus)
        val speedKmhFlow = MutableStateFlow(initialSpeedKmh)

        override val rideStatus: Flow<RideStatus> = rideStatusFlow
        override val speedKmh: Flow<Double?> = speedKmhFlow
    }

    fun TestScope.startController(
        initialMode: LightMode = LightMode.MAX,
        isConnected: Boolean = true,
        autoDimEnabled: Boolean = true,
        autoDimDelay: AutoDimDelay = AutoDimDelay.SECONDS_10,
        dimmedMode: LightMode = LightMode.DIMMED,
        rideStatus: RideStatus = RideStatus.RECORDING,
        speedKmh: Double? = 20.0,
    ): Triple<DefaultLupineBleGateway, SharedPrefsLightConfigRepository, FakeRideMotionProvider> {
        val gateway = DefaultLupineBleGateway(
            initialState = LightState(
                currentMode = initialMode,
                isConnected = isConnected,
            ),
            commandSender = {},
        )
        val configRepo = SharedPrefsLightConfigRepository(
            initialConfig = QuickDimConfig(
                dimmedMode = dimmedMode,
                autoDimEnabled = autoDimEnabled,
                autoDimDelay = autoDimDelay,
            ),
        )
        val motionProvider = FakeRideMotionProvider(
            initialRideStatus = rideStatus,
            initialSpeedKmh = speedKmh,
        )
        val controller = AutoDimController(
            gateway = gateway,
            configRepository = configRepo,
            rideMotionProvider = motionProvider,
        )
        controller.start(backgroundScope)
        runCurrent()
        return Triple(gateway, configRepo, motionProvider)
    }

    should("dim to configured dimmed mode after stationary timeout and retain previous bright mode") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(initialMode = LightMode.MAX)

        // when
        motion.speedKmhFlow.value = 0.0
        testScope.advanceTimeBy(9_999L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.MAX

        // when
        testScope.advanceTimeBy(1L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.DIMMED
        gateway.state.value.previousBrightMode shouldBe LightMode.MAX
    }

    should("dim after timeout when ride is paused even if speed is null") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.HIGH,
            rideStatus = RideStatus.RECORDING,
            speedKmh = null,
        )

        // when
        motion.rideStatusFlow.value = RideStatus.PAUSED
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.DIMMED
        gateway.state.value.previousBrightMode shouldBe LightMode.HIGH
    }

    should("preserve elapsed stationary time when transitioning from stopped recording to paused") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.MAX,
            rideStatus = RideStatus.RECORDING,
            speedKmh = 0.0,
        )

        // when
        testScope.advanceTimeBy(6_000L)
        testScope.runCurrent()
        motion.rideStatusFlow.value = RideStatus.PAUSED
        testScope.advanceTimeBy(3_999L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.MAX

        // when
        testScope.advanceTimeBy(1L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.DIMMED
    }

    should("cancel pending timer and stay bright when speed rises before timeout") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.MAX,
            speedKmh = 0.0,
        )

        // when
        testScope.advanceTimeBy(8_000L)
        testScope.runCurrent()
        motion.speedKmhFlow.value = 5.0
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.MAX
    }

    should("restore previous bright mode when speed exceeds 3 kmh and stay dimmed while creeping") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.HIGH,
            speedKmh = 0.0,
        )
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()
        gateway.state.value.currentMode shouldBe LightMode.DIMMED

        // when
        motion.speedKmhFlow.value = 1.5
        testScope.runCurrent()
        gateway.state.value.currentMode shouldBe LightMode.DIMMED

        motion.speedKmhFlow.value = 3.0
        testScope.runCurrent()
        gateway.state.value.currentMode shouldBe LightMode.DIMMED

        motion.speedKmhFlow.value = 3.1
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.HIGH
    }

    should("restore previous bright mode immediately when ride resumes from paused to recording") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.MEDIUM,
            rideStatus = RideStatus.PAUSED,
            speedKmh = 0.0,
        )
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()
        gateway.state.value.currentMode shouldBe LightMode.DIMMED

        // when
        motion.rideStatusFlow.value = RideStatus.RECORDING
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.MEDIUM
    }

    should("never auto dim while ride status is idle") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, _) = testScope.startController(
            initialMode = LightMode.MAX,
            rideStatus = RideStatus.IDLE,
            speedKmh = 0.0,
        )

        // when
        testScope.advanceTimeBy(30_000L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.MAX
    }

    should("not auto dim when disabled and cancel active timer if disabled mid stop") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, configRepo, _) = testScope.startController(
            initialMode = LightMode.MAX,
            autoDimEnabled = false,
            speedKmh = 0.0,
        )

        // when
        testScope.advanceTimeBy(20_000L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.MAX

        // when enabled then disabled before timeout
        configRepo.updateAutoDimEnabled(true)
        testScope.advanceTimeBy(5_000L)
        testScope.runCurrent()
        configRepo.updateAutoDimEnabled(false)
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.MAX
    }

    should("respect custom delay live delay updates and diffuse dimmed preset") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, configRepo, motion) = testScope.startController(
            initialMode = LightMode.HIGH,
            autoDimDelay = AutoDimDelay.SECONDS_30,
            dimmedMode = LightMode.DIFFUSE,
            speedKmh = 0.0,
        )

        // when
        testScope.advanceTimeBy(5_000L)
        testScope.runCurrent()
        gateway.state.value.currentMode shouldBe LightMode.HIGH

        configRepo.updateAutoDimDelay(AutoDimDelay.SECONDS_5)
        testScope.advanceTimeBy(5_000L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.DIFFUSE

        // when
        motion.speedKmhFlow.value = 8.0
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.HIGH
    }

    should("ignore stationary stops when lamp is off low disconnected or already dimmed") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (offGateway, _, offMotion) = testScope.startController(
            initialMode = LightMode.OFF,
            speedKmh = 0.0,
        )
        val (lowGateway, _, lowMotion) = testScope.startController(
            initialMode = LightMode.LOW,
            speedKmh = 0.0,
        )
        val (disconnectedGateway, _, disconnectedMotion) = testScope.startController(
            initialMode = LightMode.MAX,
            isConnected = false,
            speedKmh = 0.0,
        )
        val (manualDimGateway, _, manualDimMotion) = testScope.startController(
            initialMode = LightMode.DIMMED,
            speedKmh = 0.0,
        )

        // when
        testScope.advanceTimeBy(15_000L)
        testScope.runCurrent()
        offMotion.speedKmhFlow.value = 12.0
        lowMotion.speedKmhFlow.value = 12.0
        disconnectedMotion.speedKmhFlow.value = 12.0
        manualDimMotion.speedKmhFlow.value = 12.0
        testScope.runCurrent()

        // then
        offGateway.state.value.currentMode shouldBe LightMode.OFF
        lowGateway.state.value.currentMode shouldBe LightMode.LOW
        disconnectedGateway.state.value.currentMode shouldBe LightMode.MAX
        manualDimGateway.state.value.currentMode shouldBe LightMode.DIMMED
    }

    should("honor manual mode overrides while auto dimmed and rearm after moving again") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.MAX,
            speedKmh = 0.0,
        )
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()
        gateway.state.value.currentMode shouldBe LightMode.DIMMED

        // when rider manually turns lamp back to HIGH during the same stop
        gateway.applyMode(LightMode.HIGH)
        testScope.runCurrent()
        testScope.advanceTimeBy(15_000L)
        testScope.runCurrent()

        // then stays HIGH without re-dimming during the same stop
        gateway.state.value.currentMode shouldBe LightMode.HIGH

        // when rider moves then stops again
        motion.speedKmhFlow.value = 12.0
        testScope.runCurrent()
        motion.speedKmhFlow.value = 0.0
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()

        // then auto-dims on the next stop
        gateway.state.value.currentMode shouldBe LightMode.DIMMED
    }

    should("not restore if rider manually turned lamp off while auto dimmed") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.MAX,
            speedKmh = 0.0,
        )
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()
        gateway.state.value.currentMode shouldBe LightMode.DIMMED

        // when
        gateway.applyMode(LightMode.OFF)
        testScope.runCurrent()
        motion.speedKmhFlow.value = 15.0
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.OFF
    }

    should("clear auto dim state without restoring when ride ends from paused to idle") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.MAX,
            rideStatus = RideStatus.PAUSED,
            speedKmh = 0.0,
        )
        testScope.advanceTimeBy(10_000L)
        testScope.runCurrent()
        gateway.state.value.currentMode shouldBe LightMode.DIMMED

        // when
        motion.rideStatusFlow.value = RideStatus.IDLE
        testScope.runCurrent()
        motion.rideStatusFlow.value = RideStatus.RECORDING
        motion.speedKmhFlow.value = 15.0
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.DIMMED
    }

    should("not dim when speed drops to null during active recording") {
        // given
        val testScope = TestScope(StandardTestDispatcher())
        val (gateway, _, motion) = testScope.startController(
            initialMode = LightMode.MAX,
            rideStatus = RideStatus.RECORDING,
            speedKmh = 20.0,
        )

        // when GPS signal drops out in a tunnel
        motion.speedKmhFlow.value = null
        testScope.advanceTimeBy(30_000L)
        testScope.runCurrent()

        // then
        gateway.state.value.currentMode shouldBe LightMode.MAX
    }
})
