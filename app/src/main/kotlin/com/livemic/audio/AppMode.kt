package com.livemic.audio

data class ProtectionTuning(
    val gate: Int,
    val guard: Int,
    val recovery: Int,
    val hiss: Int,
    val eqLow: Int,
    val eqMid: Int,
    val eqHigh: Int
)

enum class AppMode(val label: String, val tuning: ProtectionTuning?) {
    BALANCED(
        "Balanced",
        ProtectionTuning(gate = 50, guard = 65, recovery = 55, hiss = 35, eqLow = 50, eqMid = 55, eqHigh = 50)
    ),
    LIVE_SINGING(
        "Live Singing",
        ProtectionTuning(gate = 92, guard = 58, recovery = 86, hiss = 36, eqLow = 56, eqMid = 60, eqHigh = 56)
    ),
    LIVE_SINGING_OPEN(
        "Live Singing Open",
        ProtectionTuning(gate = 98, guard = 54, recovery = 90, hiss = 33, eqLow = 57, eqMid = 59, eqHigh = 58)
    ),
    STRONG_PROTECTION(
        "Strong Protection",
        ProtectionTuning(gate = 38, guard = 88, recovery = 42, hiss = 45, eqLow = 45, eqMid = 52, eqHigh = 45)
    ),
    CUSTOM("Custom", null);

    companion object {
        fun fromLabel(label: String): AppMode {
            return entries.firstOrNull { it.label == label } ?: BALANCED
        }

        fun detectFrom(tuning: ProtectionTuning): AppMode {
            return entries.firstOrNull { it.tuning == tuning } ?: CUSTOM
        }
    }
}
