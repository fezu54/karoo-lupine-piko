package org.happycode.karoo.lupinepiko.domain

enum class AutoDimDelay(val seconds: Int) {
    SECONDS_5(seconds = 5),
    SECONDS_10(seconds = 10),
    SECONDS_15(seconds = 15),
    SECONDS_30(seconds = 30),
    ;

    val millis: Long
        get() = seconds * 1_000L

    companion object {
        val DEFAULT: AutoDimDelay = SECONDS_10
    }
}
