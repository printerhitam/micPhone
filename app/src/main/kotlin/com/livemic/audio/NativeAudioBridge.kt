package com.livemic.audio

object NativeAudioBridge {
    init {
        System.loadLibrary("livemic-lib")
    }

    external fun startEngine()
    external fun stopEngine()
    external fun getCurrentLevelDb(): Float
    external fun setProtectionTuning(gateSensitivity: Float, guardStrength: Float, recoverySpeed: Float)
    external fun setHissReduction(amount: Float)
    external fun setEqualizerBands(lowGain: Float, midGain: Float, highGain: Float)
    external fun setOutputGain(gain: Float)
    external fun getProtectionAttenuationDb(): Float
}