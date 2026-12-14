package org.happycode.karoo.lupinepiko.extension

import android.content.Context
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.KarooEffect
import io.hammerhead.karooext.models.PlayBeepPattern
import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.happycode.karoo.lupinepiko.R
import org.happycode.karoo.lupinepiko.domain.BatteryAlertLevel

class KarooBatteryAlertDispatcherTest : ShouldSpec({

    should("dispatch low battery InRideAlert and acoustic beep pattern via KarooSystemService") {
        // given
        val context = mockk<Context>()
        every { context.getString(R.string.alert_battery_low_title) } returns "Lupine Battery Low"
        every { context.getString(R.string.alert_battery_low_detail, 6.4) } returns "6.4 V — consider dimming"
        val karooSystem = mockk<KarooSystemService>(relaxed = true)
        val dispatcher = KarooBatteryAlertDispatcher(context = context, karooSystem = karooSystem)
        val dispatched = mutableListOf<KarooEffect>()

        // when
        dispatcher.dispatch(level = BatteryAlertLevel.LOW, voltage = 6.4)

        // then
        verify(exactly = 2) { karooSystem.dispatch(capture(dispatched)) }
        dispatched shouldHaveSize 2

        val alert = dispatched.filterIsInstance<InRideAlert>().single()
        alert.id shouldBe KarooBatteryAlertDispatcher.ALERT_ID_LOW
        alert.title shouldBe "Lupine Battery Low"
        alert.detail shouldBe "6.4 V — consider dimming"
        alert.autoDismissMs shouldBe KarooBatteryAlertDispatcher.AUTO_DISMISS_LOW_MS
        alert.backgroundColor shouldBe R.color.karoo_battery_medium
        alert.textColor shouldBe R.color.karoo_segment_text_on_active

        val beep = dispatched.filterIsInstance<PlayBeepPattern>().single()
        beep.tones.shouldNotBeEmpty()
    }

    should("dispatch critical battery InRideAlert and urgent beep pattern via KarooSystemService") {
        // given
        val context = mockk<Context>()
        every { context.getString(R.string.alert_battery_low_title) } returns "Lupine Battery Low"
        every { context.getString(R.string.alert_battery_low_detail, 6.4) } returns "6.4 V — consider dimming"
        every { context.getString(R.string.alert_battery_critical_title) } returns "Lupine Battery Critical"
        every { context.getString(R.string.alert_battery_critical_detail, 6.0) } returns "6.0 V — shutdown imminent"
        val karooSystem = mockk<KarooSystemService>(relaxed = true)
        val dispatcher = KarooBatteryAlertDispatcher(context = context, karooSystem = karooSystem)
        val lowEffects = mutableListOf<KarooEffect>()
        val criticalEffects = mutableListOf<KarooEffect>()

        // when
        dispatcher.dispatch(level = BatteryAlertLevel.LOW, voltage = 6.4)
        verify(exactly = 2) { karooSystem.dispatch(capture(lowEffects)) }
        dispatcher.dispatch(level = BatteryAlertLevel.CRITICAL, voltage = 6.0)
        verify(exactly = 4) { karooSystem.dispatch(capture(criticalEffects)) }

        // then
        val criticalOnly = criticalEffects.drop(2)
        criticalOnly shouldHaveSize 2

        val alert = criticalOnly.filterIsInstance<InRideAlert>().single()
        alert.id shouldBe KarooBatteryAlertDispatcher.ALERT_ID_CRITICAL
        alert.title shouldBe "Lupine Battery Critical"
        alert.detail shouldBe "6.0 V — shutdown imminent"
        alert.autoDismissMs shouldBe KarooBatteryAlertDispatcher.AUTO_DISMISS_CRITICAL_MS
        alert.backgroundColor shouldBe R.color.karoo_battery_low
        alert.textColor shouldBe R.color.karoo_segment_text_on_active

        val lowBeep = lowEffects.filterIsInstance<PlayBeepPattern>().single()
        val criticalBeep = criticalOnly.filterIsInstance<PlayBeepPattern>().single()
        criticalBeep.shouldBeInstanceOf<PlayBeepPattern>()
        criticalBeep.tones.size shouldBeGreaterThan lowBeep.tones.size
    }
})
