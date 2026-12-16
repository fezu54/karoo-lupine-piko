package org.happycode.karoo.lupinepiko.application

import org.happycode.karoo.lupinepiko.domain.BatteryAlertLevel

fun interface BatteryAlertDispatcher {
    fun dispatch(level: BatteryAlertLevel, voltage: Double)
}
