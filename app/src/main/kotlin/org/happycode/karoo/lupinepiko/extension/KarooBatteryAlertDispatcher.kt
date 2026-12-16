package org.happycode.karoo.lupinepiko.extension

import android.content.Context
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.PlayBeepPattern
import org.happycode.karoo.lupinepiko.R
import org.happycode.karoo.lupinepiko.application.BatteryAlertDispatcher
import org.happycode.karoo.lupinepiko.domain.BatteryAlertLevel

class KarooBatteryAlertDispatcher(
    private val karooSystemFactory: (Context) -> KarooSystemService = ::KarooSystemService,
) : BatteryAlertDispatcher {

    private var context: Context? = null
    private var karooSystem: KarooSystemService? = null
    private var isConnected = false
    private var pendingAlert: Pair<BatteryAlertLevel, Double>? = null

    @Synchronized
    fun connect(context: Context) {
        disconnect()
        val service = karooSystemFactory(context)
        this.context = context
        karooSystem = service
        service.connect { connected -> onConnectionChanged(service, connected) }
    }

    @Synchronized
    fun disconnect() {
        pendingAlert = null
        isConnected = false
        karooSystem?.disconnect()
        karooSystem = null
        context = null
    }

    @Synchronized
    override fun dispatch(level: BatteryAlertLevel, voltage: Double) {
        val activeSystem = karooSystem ?: return
        val activeContext = context ?: return
        if (isConnected) {
            sendAlert(activeContext, activeSystem, level, voltage)
        } else {
            pendingAlert = level to voltage
        }
    }

    @Synchronized
    private fun onConnectionChanged(service: KarooSystemService, connected: Boolean) {
        if (karooSystem !== service) return
        isConnected = connected
        if (!connected) return
        val activeContext = context ?: return
        pendingAlert?.let { (level, voltage) ->
            pendingAlert = null
            sendAlert(activeContext, service, level, voltage)
        }
    }

    private fun sendAlert(
        activeContext: Context,
        activeSystem: KarooSystemService,
        level: BatteryAlertLevel,
        voltage: Double,
    ) {
        activeSystem.dispatch(buildInRideAlert(activeContext, level, voltage))
        activeSystem.dispatch(buildBeepPattern(level))
    }

    private fun buildInRideAlert(
        activeContext: Context,
        level: BatteryAlertLevel,
        voltage: Double,
    ): InRideAlert = when (level) {
        BatteryAlertLevel.LOW -> InRideAlert(
            id = ALERT_ID_LOW,
            icon = R.drawable.ic_battery_voltage,
            title = activeContext.getString(R.string.alert_battery_low_title),
            detail = activeContext.getString(R.string.alert_battery_low_detail, voltage),
            autoDismissMs = AUTO_DISMISS_LOW_MS,
            backgroundColor = R.color.karoo_battery_medium,
            textColor = R.color.karoo_segment_text_on_active,
        )
        BatteryAlertLevel.CRITICAL -> InRideAlert(
            id = ALERT_ID_CRITICAL,
            icon = R.drawable.ic_battery_voltage,
            title = activeContext.getString(R.string.alert_battery_critical_title),
            detail = activeContext.getString(R.string.alert_battery_critical_detail, voltage),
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
