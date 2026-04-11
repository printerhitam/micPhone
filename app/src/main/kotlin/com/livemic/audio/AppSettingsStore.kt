package com.livemic.audio

import android.content.Context

class AppSettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isDarkMode(): Boolean = prefs.getBoolean(KEY_DARK_MODE, false)

    fun setDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_MODE, enabled).apply()
    }

    fun isMicRunning(): Boolean = prefs.getBoolean(KEY_MIC_RUNNING, false)

    fun setMicRunning(running: Boolean) {
        prefs.edit().putBoolean(KEY_MIC_RUNNING, running).apply()
    }

    fun getSelectedMode(): AppMode {
        val label = prefs.getString(KEY_SELECTED_MODE, AppMode.BALANCED.label) ?: AppMode.BALANCED.label
        return AppMode.fromLabel(label)
    }

    fun setSelectedMode(mode: AppMode) {
        prefs.edit().putString(KEY_SELECTED_MODE, mode.label).apply()
    }

    fun getProtectionTuning(): ProtectionTuning {
        val fallback = AppMode.BALANCED.tuning ?: ProtectionTuning(50, 65, 55, 35, 50, 55, 50)
        return ProtectionTuning(
            gate = prefs.getInt(KEY_GATE_SENSITIVITY, fallback.gate),
            guard = prefs.getInt(KEY_GUARD_STRENGTH, fallback.guard),
            recovery = prefs.getInt(KEY_RECOVERY_SPEED, fallback.recovery),
            hiss = prefs.getInt(KEY_HISS_REDUCTION, fallback.hiss),
            eqLow = prefs.getInt(KEY_EQ_BASS, fallback.eqLow),
            eqMid = prefs.getInt(KEY_EQ_PRESENCE, fallback.eqMid),
            eqHigh = prefs.getInt(KEY_EQ_TREBLE, fallback.eqHigh)
        )
    }

    fun saveProtectionTuning(tuning: ProtectionTuning) {
        prefs.edit()
            .putInt(KEY_GATE_SENSITIVITY, tuning.gate)
            .putInt(KEY_GUARD_STRENGTH, tuning.guard)
            .putInt(KEY_RECOVERY_SPEED, tuning.recovery)
            .putInt(KEY_HISS_REDUCTION, tuning.hiss)
            .putInt(KEY_EQ_BASS, tuning.eqLow)
            .putInt(KEY_EQ_PRESENCE, tuning.eqMid)
            .putInt(KEY_EQ_TREBLE, tuning.eqHigh)
            .apply()
    }

    fun applyModePreset(mode: AppMode) {
        setSelectedMode(mode)
        mode.tuning?.let { saveProtectionTuning(it) }
    }

    fun getOutputVolume(): Int = prefs.getInt(KEY_OUTPUT_VOLUME, 100)

    fun setOutputVolume(volumePercent: Int) {
        prefs.edit().putInt(KEY_OUTPUT_VOLUME, volumePercent.coerceIn(0, 150)).apply()
    }

    companion object {
        private const val PREFS_NAME = "micphone_prefs"
        private const val KEY_MIC_RUNNING = "mic_running"
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_SELECTED_MODE = "selected_mode"
        private const val KEY_GATE_SENSITIVITY = "gate_sensitivity"
        private const val KEY_GUARD_STRENGTH = "guard_strength"
        private const val KEY_RECOVERY_SPEED = "recovery_speed"
        private const val KEY_HISS_REDUCTION = "hiss_reduction"
        private const val KEY_EQ_BASS = "eq_bass"
        private const val KEY_EQ_PRESENCE = "eq_presence"
        private const val KEY_EQ_TREBLE = "eq_treble"
        private const val KEY_OUTPUT_VOLUME = "output_volume"
    }
}
