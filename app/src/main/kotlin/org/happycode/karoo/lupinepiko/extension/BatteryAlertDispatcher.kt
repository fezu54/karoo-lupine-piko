package org.happycode.karoo.lupinepiko.extension

import android.content.Context
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.PlayBeepPattern
import org.happycode.karoo.lupinepiko.R
import org.happycode.karoo.lupinepiko.domain.BatteryAlertLevel

fun interface BatteryAlertDispatcher {
    fun dispatch(level: BatteryAlertLevel, voltage: Double)
}

class KarooBatteryAlertDispatcher(
    private val context: Context,
    private val karooSystem: KarooSystemService,
) : BatteryAlertDispatcher {

    override fun dispatch(level: BatteryAlertLevel, voltage: Double) {
        karooSystem.dispatch(buildInRideAlert(level = level, voltage = voltage))
        karooSystem.dispatch(buildBeepPattern(level))
    }

    private fun buildInRideAlert(level: BatteryAlertLevel, voltage: Double): InRideAlert = when (level) {
        BatteryAlertLevel.LOW -> InRideAlert(
            id = ALERT_ID_LOW,
            icon = R.drawable.ic_battery_voltage,
            title = context.getString(R.string.alert_battery_low_title),
            detail = context.getString(R.string.alert_battery_low_detail, voltage),
            autoDismissMs = AUTO_DISMISS_LOW_MS,
            backgroundColor = R.color.karoo_battery_medium,
            textColor = R.color.karoo_segment_text_on_active,
        )
        BatteryAlertLevel.CRITICAL -> InRideAlert(
            id = ALERT_ID_CRITICAL,
            icon = R.drawable.ic_battery_voltage,
            title = context.getString(R.string.alert_battery_critical_title),
            detail = context.getString(R.string.alert_battery_critical_detail, voltage),
            autoDismissMs = AUTO_DISMISS_CRITICAL_MS,
            backgroundColor = R.color.karoo_battery_low,
            textColor = R.color.karoo_segment_text_on_active,
        )
    }

    private fun buildBeepPattern(level: BatteryAlertLevel): PlayBeepPattern = when (level) {
        BatteryAlertLevel.LOW -> PlayBeepPattern(
            tones = listOf(
                PlayBeepPattern.Tone(frequency = 3_500, durationMs = 180),
                PlayBeepPattern.Tone(frequency = null, durationMs = 120),
                PlayBeepPattern.Tone(frequency = 3_500, durationMs = 180),
            ),
        )
        BatteryAlertLevel.CRITICAL -> PlayBeepPattern(
            tones = listOf(
                PlayBeepPattern.Tone(frequency = 4_200, durationMs = 220),
                PlayBeepPattern.Tone(frequency = null, durationMs = 100),
                PlayBeepPattern.Tone(frequency = 4_200, durationMs = 220),
                PlayBeepPattern.Tone(frequency = null, durationMs = 100),
                PlayBeepPattern.Tone(frequency = 4_200, durationMs = 350),
            ),
        )
    }

    companion object {
        const val ALERT_ID_LOW = "lupine-battery-low"
        const val ALERT_ID_CRITICAL = "lupine-battery-critical"
        const val AUTO_DISMISS_LOW_MS = 5_000L
        const val AUTO_DISMISS_CRITICAL_MS = 10_000L
    }
}
