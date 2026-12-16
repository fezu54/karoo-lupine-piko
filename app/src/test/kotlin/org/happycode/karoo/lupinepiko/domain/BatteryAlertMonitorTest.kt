package org.happycode.karoo.lupinepiko.domain

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe

class BatteryAlertMonitorTest : ShouldSpec({

    should("not trigger alert when battery voltage stays above low threshold") {
        // given
        val monitor = BatteryAlertMonitor()

        // when
        val readings = listOf(7.5, 6.6, 6.6, 6.6).map { monitor.evaluate(it) }

        // then
        readings shouldBe listOf(null, null, null, null)
    }

    should("not trigger alert when a single reading sags below low threshold under load") {
        // given
        val monitor = BatteryAlertMonitor()

        // when
        val sag = monitor.evaluate(6.4)
        val recovered = monitor.evaluate(6.9)
        val sagAgain = monitor.evaluate(6.4)

        // then
        sag shouldBe null
        recovered shouldBe null
        sagAgain shouldBe null
    }

    should("trigger low battery alert once when two consecutive readings are at or below low threshold") {
        // given
        val monitor = BatteryAlertMonitor()

        // when
        val firstLow = monitor.evaluate(6.5)
        val confirmedLow = monitor.evaluate(6.4)
        val repeatedLow = monitor.evaluate(6.4)

        // then
        firstLow shouldBe null
        confirmedLow shouldBe BatteryAlertLevel.LOW
        repeatedLow shouldBe null
    }

    should("suppress repeated low battery alerts when voltage fluctuates within hysteresis band") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.5)
        monitor.evaluate(6.5) shouldBe BatteryAlertLevel.LOW

        // when
        val partialRecovery = monitor.evaluate(6.7)
        val sagAgain = listOf(6.4, 6.4).map { monitor.evaluate(it) }

        // then
        partialRecovery shouldBe null
        sagAgain shouldBe listOf(null, null)
    }

    should("re-arm low battery alert when voltage recovers by hysteresis margin") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.5)
        monitor.evaluate(6.5) shouldBe BatteryAlertLevel.LOW

        // when
        val recovered = monitor.evaluate(6.8)
        val droppedAgain = listOf(6.5, 6.5).map { monitor.evaluate(it) }

        // then
        recovered shouldBe null
        droppedAgain shouldBe listOf(null, BatteryAlertLevel.LOW)
    }

    should("escalate from low to critical alert when two consecutive readings are at or below critical threshold") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.5)
        monitor.evaluate(6.5) shouldBe BatteryAlertLevel.LOW

        // when
        val readings = listOf(6.1, 6.0, 6.0).map { monitor.evaluate(it) }

        // then
        readings shouldBe listOf(null, BatteryAlertLevel.CRITICAL, null)
    }

    should("trigger only critical alert when voltage drops directly below critical threshold") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(7.5) shouldBe null

        // when
        val readings = listOf(6.0, 6.0, 6.2, 6.2).map { monitor.evaluate(it) }

        // then
        readings shouldBe listOf(null, BatteryAlertLevel.CRITICAL, null, null)
    }

    should("re-arm critical alert when voltage recovers by hysteresis margin above critical threshold") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.0)
        monitor.evaluate(6.0) shouldBe BatteryAlertLevel.CRITICAL

        // when
        val recoveredCritical = monitor.evaluate(6.4)
        val droppedCriticalAgain = listOf(6.1, 6.1).map { monitor.evaluate(it) }

        // then
        recoveredCritical shouldBe null
        droppedCriticalAgain shouldBe listOf(null, BatteryAlertLevel.CRITICAL)
    }

    should("ignore zero or negative voltage readings when counting consecutive low readings") {
        // given
        val monitor = BatteryAlertMonitor()

        // when
        val readings = listOf(6.5, 0.0, -1.0, 6.5).map { monitor.evaluate(it) }

        // then
        readings shouldBe listOf(null, null, null, BatteryAlertLevel.LOW)
    }
})
