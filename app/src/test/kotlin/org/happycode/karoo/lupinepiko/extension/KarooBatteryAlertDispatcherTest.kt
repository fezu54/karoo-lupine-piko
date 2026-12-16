package org.happycode.karoo.lupinepiko.extension

import android.content.Context
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.KarooEffect
import io.hammerhead.karooext.models.PlayBeepPattern
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.happycode.karoo.lupinepiko.R
import org.happycode.karoo.lupinepiko.domain.BatteryAlertLevel

class KarooBatteryAlertDispatcherTest : ShouldSpec({

    class KarooSystemFake {
        val effects = mutableListOf<KarooEffect>()
        var onConnection: ((Boolean) -> Unit)? = null
        val service = mockk<KarooSystemService>(relaxed = true) {
            every { connect(any()) } answers { onConnection = firstArg() }
            every { dispatch(any<KarooEffect>()) } answers { effects.add(firstArg()); true }
        }
    }

    fun stringContext() = mockk<Context> {
        every { getString(R.string.alert_battery_low_title) } returns "Lupine Battery Low"
        every { getString(R.string.alert_battery_low_detail, 6.4) } returns "Lamp battery at 6.4 V"
        every { getString(R.string.alert_battery_critical_title) } returns "Lupine Battery Critical"
        every { getString(R.string.alert_battery_critical_detail, 6.0) } returns "Lamp battery at 6.0 V — recharge soon"
    }

    fun connectedDispatcher(karooSystem: KarooSystemFake) =
        KarooBatteryAlertDispatcher(karooSystemFactory = { karooSystem.service }).apply {
            connect(stringContext())
            karooSystem.onConnection?.invoke(true)
        }

    should("dispatch low battery banner and beep pattern when Karoo system is connected") {
        // given
        val karooSystem = KarooSystemFake()
        val dispatcher = connectedDispatcher(karooSystem)

        // when
        dispatcher.dispatch(level = BatteryAlertLevel.LOW, voltage = 6.4)

        // then
        karooSystem.effects shouldHaveSize 2
        val alert = karooSystem.effects.filterIsInstance<InRideAlert>().single()
        alert.id shouldBe KarooBatteryAlertDispatcher.ALERT_ID_LOW
        alert.title shouldBe "Lupine Battery Low"
        alert.detail shouldBe "Lamp battery at 6.4 V"
        alert.autoDismissMs shouldBe KarooBatteryAlertDispatcher.AUTO_DISMISS_LOW_MS
        alert.backgroundColor shouldBe R.color.karoo_battery_medium
        alert.textColor shouldBe R.color.karoo_segment_text_on_active
        karooSystem.effects.filterIsInstance<PlayBeepPattern>().single().tones.size shouldBe 3
    }

    should("dispatch critical banner with a longer beep pattern when Karoo system is connected") {
        // given
        val karooSystem = KarooSystemFake()
        val dispatcher = connectedDispatcher(karooSystem)

        // when
        dispatcher.dispatch(level = BatteryAlertLevel.CRITICAL, voltage = 6.0)

        // then
        karooSystem.effects shouldHaveSize 2
        val alert = karooSystem.effects.filterIsInstance<InRideAlert>().single()
        alert.id shouldBe KarooBatteryAlertDispatcher.ALERT_ID_CRITICAL
        alert.title shouldBe "Lupine Battery Critical"
        alert.detail shouldBe "Lamp battery at 6.0 V — recharge soon"
        alert.autoDismissMs shouldBe KarooBatteryAlertDispatcher.AUTO_DISMISS_CRITICAL_MS
        alert.backgroundColor shouldBe R.color.karoo_battery_low
        alert.textColor shouldBe R.color.karoo_segment_text_on_active
        karooSystem.effects.filterIsInstance<PlayBeepPattern>().single().tones.size shouldBeGreaterThan 3
    }

    should("hold the latest alert and deliver it when Karoo system connection completes") {
        // given
        val karooSystem = KarooSystemFake()
        val dispatcher = KarooBatteryAlertDispatcher(karooSystemFactory = { karooSystem.service })
        dispatcher.connect(stringContext())

        // when
        dispatcher.dispatch(level = BatteryAlertLevel.LOW, voltage = 6.4)
        dispatcher.dispatch(level = BatteryAlertLevel.CRITICAL, voltage = 6.0)
        val effectsBeforeConnection = karooSystem.effects.toList()
        karooSystem.onConnection?.invoke(true)

        // then
        effectsBeforeConnection.shouldBeEmpty()
        karooSystem.effects shouldHaveSize 2
        karooSystem.effects.filterIsInstance<InRideAlert>().single().id shouldBe
            KarooBatteryAlertDispatcher.ALERT_ID_CRITICAL
    }

    should("not dispatch alerts when Karoo system connection was never started") {
        // given
        val karooSystem = KarooSystemFake()
        val dispatcher = KarooBatteryAlertDispatcher(karooSystemFactory = { karooSystem.service })

        // when
        dispatcher.dispatch(level = BatteryAlertLevel.LOW, voltage = 6.4)

        // then
        karooSystem.effects.shouldBeEmpty()
    }

    should("disconnect Karoo system and discard pending alert when dispatcher is disconnected") {
        // given
        val karooSystem = KarooSystemFake()
        val dispatcher = KarooBatteryAlertDispatcher(karooSystemFactory = { karooSystem.service })
        dispatcher.connect(stringContext())
        dispatcher.dispatch(level = BatteryAlertLevel.LOW, voltage = 6.4)

        // when
        dispatcher.disconnect()
        karooSystem.onConnection?.invoke(true)

        // then
        verify(exactly = 1) { karooSystem.service.disconnect() }
        karooSystem.effects.shouldBeEmpty()
    }
})
