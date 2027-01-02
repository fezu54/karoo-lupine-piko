package org.happycode.karoo.lupinepiko.domain

enum class LupineModel(val startsInLowBeam: Boolean = false) {
    PIKO_R_2019,
    PIKO_CLASSIC,
    BLIKA,
    BLIKA_2,
    ALPHA,
    NANO_AF(startsInLowBeam = true),
    UNKNOWN,
}
