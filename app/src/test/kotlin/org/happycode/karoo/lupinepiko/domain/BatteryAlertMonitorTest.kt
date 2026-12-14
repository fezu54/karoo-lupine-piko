package org.happycode.karoo.lupinepiko.domain

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.shouldBe

class BatteryAlertMonitorTest : ShouldSpec({

    should("not trigger alert when battery voltage stays above low threshold") {
        // given
        val monitor = BatteryAlertMonitor()

        // when
        val highReading = monitor.evaluate(7.5)
        val nearThreshold = monitor.evaluate(6.6)

        // then
        highReading shouldBe null
        nearThreshold shouldBe null
    }

    should("trigger low battery alert once when voltage reaches or drops below low threshold") {
        // given
        val monitor = BatteryAlertMonitor()

        // when
        val firstLow = monitor.evaluate(6.5)
        val repeatedLow = monitor.evaluate(6.4)

        // then
        firstLow shouldBe BatteryAlertLevel.LOW
        repeatedLow shouldBe null
    }

    should("suppress repeated low battery alerts while voltage fluctuates within hysteresis band") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.5) shouldBe BatteryAlertLevel.LOW

        // when
        val partialRecovery = monitor.evaluate(6.7)
        val sagAgain = monitor.evaluate(6.4)

        // then
        partialRecovery shouldBe null
        sagAgain shouldBe null
    }

    should("re-arm low battery alert when voltage recovers by hysteresis margin") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.5) shouldBe BatteryAlertLevel.LOW

        // when
        val recovered = monitor.evaluate(6.8)
        val droppedAgain = monitor.evaluate(6.5)

        // then
        recovered shouldBe null
        droppedAgain shouldBe BatteryAlertLevel.LOW
    }

    should("escalate from low to critical alert when voltage drops to or below critical threshold") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.5) shouldBe BatteryAlertLevel.LOW

        // when
        val firstCritical = monitor.evaluate(6.1)
        val repeatedCritical = monitor.evaluate(6.0)

        // then
        firstCritical shouldBe BatteryAlertLevel.CRITICAL
        repeatedCritical shouldBe null
    }

    should("trigger critical alert and suppress low alert when voltage drops directly below critical threshold") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(7.5) shouldBe null

        // when
        val directCritical = monitor.evaluate(6.0)
        val bounceAboveCritical = monitor.evaluate(6.2)

        // then
        directCritical shouldBe BatteryAlertLevel.CRITICAL
        bounceAboveCritical shouldBe null
    }

    should("re-arm critical alert when voltage recovers by hysteresis margin above critical threshold") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.0) shouldBe BatteryAlertLevel.CRITICAL

        // when
        val recoveredCritical = monitor.evaluate(6.4)
        val droppedCriticalAgain = monitor.evaluate(6.1)

        // then
        recoveredCritical shouldBe null
        droppedCriticalAgain shouldBe BatteryAlertLevel.CRITICAL
    }

    should("ignore zero or negative voltage readings") {
        // given
        val monitor = BatteryAlertMonitor()

        // when
        val zeroReading = monitor.evaluate(0.0)
        val negativeReading = monitor.evaluate(-1.0)
        val validLowReading = monitor.evaluate(6.5)

        // then
        zeroReading shouldBe null
        negativeReading shouldBe null
        validLowReading shouldBe BatteryAlertLevel.LOW
    }

    should("re-arm both alert levels when reset is called") {
        // given
        val monitor = BatteryAlertMonitor()
        monitor.evaluate(6.5) shouldBe BatteryAlertLevel.LOW
        monitor.evaluate(6.1) shouldBe BatteryAlertLevel.CRITICAL

        // when
        monitor.reset()
        val lowAfterReset = monitor.evaluate(6.5)
        val criticalAfterReset = monitor.evaluate(6.1)

        // then
        lowAfterReset shouldBe BatteryAlertLevel.LOW
        criticalAfterReset shouldBe BatteryAlertLevel.CRITICAL
    }
})
