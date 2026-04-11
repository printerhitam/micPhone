#include <jni.h>
#include <oboe/Oboe.h>
#include <android/log.h>
#include <cstring>
#include <atomic>
#include <algorithm>
#include <cmath>

using namespace oboe;

#define LOG_TAG "LiveMicEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::atomic<float> gLevelDb{-90.0f};
static std::atomic<float> gGateSensitivity{0.50f};
static std::atomic<float> gGuardStrength{0.65f};
static std::atomic<float> gRecoverySpeed{0.55f};
static std::atomic<float> gHissReduction{0.35f};
static std::atomic<float> gEqLowGain{1.0f};
static std::atomic<float> gEqMidGain{1.0f};
static std::atomic<float> gEqHighGain{1.0f};
static std::atomic<float> gOutputGain{1.0f};
static std::atomic<float> gProtectionAttenuationDb{0.0f};

class LiveMicEngine : public AudioStreamDataCallback {
public:
    ManagedStream mRecordingStream;
    ManagedStream mPlaybackStream;
    bool mRunning = false;
    int32_t mStartupRampFramesTotal = 0;
    int32_t mStartupRampFramesRemaining = 0;
    float mLimiterEnvelope = 0.0f;
    float mCurrentGain = 1.0f;
    float mNoiseGateGain = 1.0f;
    float mAntiFeedbackGain = 1.0f;
    int32_t mFeedbackHoldFramesRemaining = 0;
    float mHighPassAlpha = 0.0f;
    float mHighPassInputPrev = 0.0f;
    float mHighPassOutputPrev = 0.0f;
    float mEqLowAlpha = 0.0f;
    float mEqHighAlpha = 0.0f;
    float mEqLowState = 0.0f;
    float mEqHighInputPrev = 0.0f;
    float mEqHighOutputPrev = 0.0f;
    float mDehissAlpha = 0.0f;
    float mDehissState = 0.0f;
    int32_t mBlastHoldFramesRemaining = 0;

    static bool openOutputStream(AudioStreamBuilder &builder, ManagedStream &stream) {
        Result result = builder.setSharingMode(SharingMode::Exclusive)->openManagedStream(stream);
        if (result == Result::OK && stream) return true;

        LOGI("Output exclusive mode unavailable, falling back to shared mode");
        result = builder.setSharingMode(SharingMode::Shared)->openManagedStream(stream);
        return result == Result::OK && stream;
    }

    static bool openInputStream(AudioStreamBuilder &builder, ManagedStream &stream) {
        Result result = builder.setSharingMode(SharingMode::Exclusive)->openManagedStream(stream);
        if (result == Result::OK && stream) return true;

        LOGI("Input exclusive mode unavailable, falling back to shared mode");
        result = builder.setSharingMode(SharingMode::Shared)->openManagedStream(stream);
        return result == Result::OK && stream;
    }

    void start() {
        if (mRunning) return;

        AudioStreamBuilder outputBuilder;
        outputBuilder.setDirection(Direction::Output)
                     ->setAudioApi(AudioApi::AAudio)
                     ->setPerformanceMode(PerformanceMode::LowLatency)
                     ->setUsage(Usage::Game)
                     ->setContentType(ContentType::Speech)
                     ->setFormat(AudioFormat::Float)
                     ->setChannelCount(ChannelCount::Mono)
                     ->setDataCallback(this)
                     ->setSampleRateConversionQuality(SampleRateConversionQuality::Fastest);

        if (!openOutputStream(outputBuilder, mPlaybackStream)) {
            LOGE("Failed to open output stream");
            return;
        }

        AudioStreamBuilder inputBuilder;
        inputBuilder.setDirection(Direction::Input)
                    ->setAudioApi(AudioApi::AAudio)
                    ->setPerformanceMode(PerformanceMode::LowLatency)
                    ->setInputPreset(InputPreset::Unprocessed)
                    ->setSampleRate(mPlaybackStream->getSampleRate())
                    ->setFormat(mPlaybackStream->getFormat())
                    ->setChannelCount(mPlaybackStream->getChannelCount())
                    ->setSampleRateConversionQuality(SampleRateConversionQuality::Fastest);

        if (!openInputStream(inputBuilder, mRecordingStream)) {
            LOGE("Failed to open input stream");
            mPlaybackStream.reset();
            return;
        }

        const int32_t framesPerBurst = mPlaybackStream->getFramesPerBurst();
        if (framesPerBurst > 0) {
            mPlaybackStream->setBufferSizeInFrames(std::max(framesPerBurst, 96));
        }

        if (mPlaybackStream->requestStart() != Result::OK) {
            LOGE("Failed to start output stream");
            stop();
            return;
        }

        if (mRecordingStream->requestStart() != Result::OK) {
            LOGE("Failed to start input stream");
            stop();
            return;
        }

        mStartupRampFramesTotal = std::max(mPlaybackStream->getSampleRate() / 12, 1);
        mStartupRampFramesRemaining = mStartupRampFramesTotal;
        mLimiterEnvelope = 0.0f;
        mCurrentGain = 1.0f;
        mNoiseGateGain = 1.0f;
        mAntiFeedbackGain = 1.0f;
        mFeedbackHoldFramesRemaining = 0;
        const float sampleRateF = static_cast<float>(std::max(mPlaybackStream->getSampleRate(), 8000));
        const float cutoffHz = 45.0f;
        const float rc = 1.0f / (2.0f * static_cast<float>(M_PI) * cutoffHz);
        const float dt = 1.0f / sampleRateF;
        mHighPassAlpha = rc / (rc + dt);
        const float eqLowCutHz = 220.0f;
        const float eqHighCutHz = 2800.0f;
        const float eqLowRc = 1.0f / (2.0f * static_cast<float>(M_PI) * eqLowCutHz);
        const float eqHighRc = 1.0f / (2.0f * static_cast<float>(M_PI) * eqHighCutHz);
        mEqLowAlpha = dt / (eqLowRc + dt);
        mEqHighAlpha = eqHighRc / (eqHighRc + dt);
        mHighPassInputPrev = 0.0f;
        mHighPassOutputPrev = 0.0f;
        mEqLowState = 0.0f;
        mEqHighInputPrev = 0.0f;
        mEqHighOutputPrev = 0.0f;
        mDehissState = 0.0f;
        mBlastHoldFramesRemaining = 0;
        mRunning = true;
        LOGI("Audio engine started");
    }

    // THE BRIDGE: Output callback pulls mic frames directly to reduce queueing latency.
    DataCallbackResult onAudioReady(AudioStream *oboeStream, void *audioData, int32_t numFrames) override {
        (void)oboeStream;
        if (!mRecordingStream || !mRunning) {
            const int32_t sampleCount = numFrames * static_cast<int32_t>(mPlaybackStream ? mPlaybackStream->getChannelCount() : 1);
            std::memset(audioData, 0, static_cast<size_t>(sampleCount) * sizeof(float));
            return DataCallbackResult::Continue;
        }

        ResultWithValue<int32_t> readResult = mRecordingStream->read(audioData, numFrames, 0);
        if (!readResult) {
            const int32_t sampleCount = numFrames * static_cast<int32_t>(mPlaybackStream->getChannelCount());
            std::memset(audioData, 0, static_cast<size_t>(sampleCount) * sizeof(float));
            return DataCallbackResult::Continue;
        }

        const int32_t framesRead = readResult.value();
        float rmsAccum = 0.0f;
        float peakAbs = 0.0f;
        const int32_t channelCount = static_cast<int32_t>(mPlaybackStream->getChannelCount());
        const float *floatDataRead = static_cast<const float *>(audioData);
        const int32_t sampleCount = framesRead * channelCount;
        for (int32_t i = 0; i < sampleCount; ++i) {
            const float sample = floatDataRead[i];
            const float absSample = std::fabs(sample);
            peakAbs = std::max(peakAbs, absSample);
            rmsAccum += sample * sample;
        }
        const float rms = sampleCount > 0 ? std::sqrt(rmsAccum / static_cast<float>(sampleCount)) : 0.0f;
        const float db = 20.0f * std::log10(rms + 1e-7f);
        gLevelDb.store(std::max(-90.0f, std::min(0.0f, db)), std::memory_order_relaxed);

        const float gateSensitivity = std::clamp(gGateSensitivity.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float guardStrength = std::clamp(gGuardStrength.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float recoverySpeed = std::clamp(gRecoverySpeed.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float hissReduction = std::clamp(gHissReduction.load(std::memory_order_relaxed), 0.0f, 1.0f);
        const float eqLowGain = std::clamp(gEqLowGain.load(std::memory_order_relaxed), 0.4f, 1.6f);
        const float eqMidGain = std::clamp(gEqMidGain.load(std::memory_order_relaxed), 0.4f, 1.6f);
        const float eqHighGain = std::clamp(gEqHighGain.load(std::memory_order_relaxed), 0.4f, 1.6f);
        const float outputGain = std::clamp(gOutputGain.load(std::memory_order_relaxed), 0.0f, 1.5f);
        const float dehissCutoffHz = 14000.0f - (9000.0f * hissReduction);
        const float dehissX = std::exp(-2.0f * static_cast<float>(M_PI) * dehissCutoffHz /
                           static_cast<float>(std::max(mPlaybackStream->getSampleRate(), 8000)));
        mDehissAlpha = 1.0f - std::clamp(dehissX, 0.0f, 0.999f);

        // Idle noise gate: keep a small floor to avoid pops while blocking quiet feedback build-up.
        const float gateShiftDb = (0.5f - gateSensitivity) * 18.0f;
        const float gateOpenDb = -46.0f + gateShiftDb;
        const float gateCloseDb = gateOpenDb - 9.0f;
        const bool gateShouldOpen = (db >= gateOpenDb) || ((db >= gateCloseDb) && (mNoiseGateGain > 0.8f));
        const float gateFloorGain = 0.10f - (0.08f * gateSensitivity);
        const float gateTargetGain = gateShouldOpen ? 1.0f : std::clamp(gateFloorGain, 0.02f, 0.10f);
        const float gateCoeff = gateShouldOpen
                ? (0.10f + (0.16f * recoverySpeed))
            : (0.03f + (0.09f * guardStrength));
        mNoiseGateGain += gateCoeff * (gateTargetGain - mNoiseGateGain);

        // Tonal feedback usually has low crest factor and rises quickly at higher levels.
        const float crest = peakAbs / (rms + 1e-6f);
        const float feedbackTriggerDb = -26.0f - (6.0f * guardStrength);
        const bool likelyFeedbackTone = (db > feedbackTriggerDb) && (crest < 1.50f);
        const int32_t sampleRate = std::max(mPlaybackStream->getSampleRate(), 8000);
        if (likelyFeedbackTone) {
            mFeedbackHoldFramesRemaining = sampleRate / 7 + static_cast<int32_t>(sampleRate * 0.25f * guardStrength);
        } else if (mFeedbackHoldFramesRemaining > 0) {
            mFeedbackHoldFramesRemaining = std::max(0, mFeedbackHoldFramesRemaining - framesRead);
        }

        // Air blasts and wind turbulence can quickly trigger looped noise near a loud speaker.
        const float blastTriggerDb = -22.0f - (6.0f * guardStrength);
        const bool likelyBlast = (db > blastTriggerDb) && (crest > 4.0f);
        if (likelyBlast) {
            mBlastHoldFramesRemaining = sampleRate / 3 + static_cast<int32_t>(sampleRate * 0.30f * guardStrength);
        } else if (mBlastHoldFramesRemaining > 0) {
            mBlastHoldFramesRemaining = std::max(0, mBlastHoldFramesRemaining - framesRead);
        }

        const float feedbackDuckGain = 0.50f - (0.24f * guardStrength);
        const float blastDuckGain = 0.22f - (0.16f * guardStrength);
        const float feedbackTargetGain = mFeedbackHoldFramesRemaining > 0 ? std::clamp(feedbackDuckGain, 0.22f, 0.52f) : 1.0f;
        const float blastTargetGain = mBlastHoldFramesRemaining > 0 ? std::clamp(blastDuckGain, 0.06f, 0.24f) : 1.0f;
        const float antiFeedbackTarget = std::min(feedbackTargetGain, blastTargetGain);
        const float releaseCoeff = 0.02f + (0.12f * recoverySpeed);
        const float feedbackCoeff = antiFeedbackTarget < mAntiFeedbackGain ? 0.30f : releaseCoeff;
        mAntiFeedbackGain += feedbackCoeff * (antiFeedbackTarget - mAntiFeedbackGain);

        float *floatData = static_cast<float *>(audioData);
        for (int32_t frame = 0; frame < framesRead; ++frame) {
            float rampGain = 1.0f;
            if (mStartupRampFramesRemaining > 0) {
                const float progress = 1.0f - (static_cast<float>(mStartupRampFramesRemaining) /
                                               static_cast<float>(mStartupRampFramesTotal));
                rampGain = std::clamp(progress, 0.0f, 1.0f);
                --mStartupRampFramesRemaining;
            }

            for (int32_t channel = 0; channel < channelCount; ++channel) {
                const int32_t index = frame * channelCount + channel;
                const float inputSample = floatData[index];
                const float highPassed = mHighPassAlpha * (mHighPassOutputPrev + inputSample - mHighPassInputPrev);
                mHighPassInputPrev = inputSample;
                mHighPassOutputPrev = highPassed;

                // 3-band equalizer: low (LP), high (HP), and derived mid band.
                mEqLowState += mEqLowAlpha * (highPassed - mEqLowState);
                const float lowBand = mEqLowState;
                const float highBand = mEqHighAlpha * (mEqHighOutputPrev + highPassed - mEqHighInputPrev);
                mEqHighInputPrev = highPassed;
                mEqHighOutputPrev = highBand;
                const float midBand = highPassed - lowBand - highBand;
                float eqSample = (lowBand * eqLowGain) + (midBand * eqMidGain) + (highBand * eqHighGain);

                // Hiss reducer: attenuate constant high-frequency hash without hard noise suppression.
                mDehissState += mDehissAlpha * (eqSample - mDehissState);
                const float dehissMix = hissReduction * 0.55f;
                eqSample = (eqSample * (1.0f - dehissMix)) + (mDehissState * dehissMix);

                float sample = eqSample * rampGain * mNoiseGateGain * mAntiFeedbackGain * outputGain;
                const float absSample = std::fabs(sample);

                if (absSample > mLimiterEnvelope) {
                    mLimiterEnvelope = absSample;
                } else {
                    mLimiterEnvelope = (0.995f * mLimiterEnvelope) + (0.005f * absSample);
                }

                const float targetGain = mLimiterEnvelope > 0.92f
                    ? (0.92f / (mLimiterEnvelope + 1e-6f))
                        : 1.0f;
                mCurrentGain += 0.18f * (targetGain - mCurrentGain);
                sample *= mCurrentGain;

                floatData[index] = std::clamp(sample, -0.98f, 0.98f);
            }
        }

        if (framesRead < numFrames) {
            std::memset(floatData + (framesRead * channelCount), 0,
                        static_cast<size_t>(numFrames - framesRead) * static_cast<size_t>(channelCount) * sizeof(float));
        }

        const float protectionGain = std::clamp(mNoiseGateGain * mAntiFeedbackGain, 0.01f, 1.0f);
        const float protectionDb = 20.0f * std::log10(protectionGain + 1e-7f);
        gProtectionAttenuationDb.store(std::clamp(protectionDb, -48.0f, 0.0f), std::memory_order_relaxed);

        return DataCallbackResult::Continue;
    }

    void stop() {
        if (!mRunning && !mRecordingStream && !mPlaybackStream) return;

        if (mRecordingStream) {
            mRecordingStream->requestStop();
            mRecordingStream->close();
            mRecordingStream.reset();
        }
        if (mPlaybackStream) {
            mPlaybackStream->requestStop();
            mPlaybackStream->close();
            mPlaybackStream.reset();
        }
        mRunning = false;
        mStartupRampFramesTotal = 0;
        mStartupRampFramesRemaining = 0;
        mLimiterEnvelope = 0.0f;
        mCurrentGain = 1.0f;
        mNoiseGateGain = 1.0f;
        mAntiFeedbackGain = 1.0f;
        mFeedbackHoldFramesRemaining = 0;
        mHighPassAlpha = 0.0f;
        mHighPassInputPrev = 0.0f;
        mHighPassOutputPrev = 0.0f;
        mEqLowAlpha = 0.0f;
        mEqHighAlpha = 0.0f;
        mEqLowState = 0.0f;
        mEqHighInputPrev = 0.0f;
        mEqHighOutputPrev = 0.0f;
        mDehissAlpha = 0.0f;
        mDehissState = 0.0f;
        mBlastHoldFramesRemaining = 0;
        gLevelDb.store(-90.0f, std::memory_order_relaxed);
        gProtectionAttenuationDb.store(0.0f, std::memory_order_relaxed);
        LOGI("Audio engine stopped");
    }
};

static LiveMicEngine engine;

extern "C" JNIEXPORT void JNICALL Java_com_livemic_MainActivity_startEngine(JNIEnv *env, jobject) { engine.start(); }
extern "C" JNIEXPORT void JNICALL Java_com_livemic_MainActivity_stopEngine(JNIEnv *env, jobject) { engine.stop(); }
extern "C" JNIEXPORT jfloat JNICALL Java_com_livemic_MainActivity_getCurrentLevelDb(JNIEnv *env, jobject) {
    (void)env;
    return gLevelDb.load(std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_livemic_MainActivity_setProtectionTuning(
        JNIEnv *env, jobject, jfloat gateSensitivity, jfloat guardStrength, jfloat recoverySpeed) {
    (void)env;
    gGateSensitivity.store(std::clamp(static_cast<float>(gateSensitivity), 0.0f, 1.0f), std::memory_order_relaxed);
    gGuardStrength.store(std::clamp(static_cast<float>(guardStrength), 0.0f, 1.0f), std::memory_order_relaxed);
    gRecoverySpeed.store(std::clamp(static_cast<float>(recoverySpeed), 0.0f, 1.0f), std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_livemic_MainActivity_setHissReduction(
        JNIEnv *env, jobject, jfloat amount) {
    (void)env;
    gHissReduction.store(std::clamp(static_cast<float>(amount), 0.0f, 1.0f), std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_livemic_MainActivity_setEqualizerBands(
        JNIEnv *env, jobject, jfloat lowGain, jfloat midGain, jfloat highGain) {
    (void)env;
    gEqLowGain.store(std::clamp(static_cast<float>(lowGain), 0.4f, 1.6f), std::memory_order_relaxed);
    gEqMidGain.store(std::clamp(static_cast<float>(midGain), 0.4f, 1.6f), std::memory_order_relaxed);
    gEqHighGain.store(std::clamp(static_cast<float>(highGain), 0.4f, 1.6f), std::memory_order_relaxed);
}
extern "C" JNIEXPORT jfloat JNICALL Java_com_livemic_MainActivity_getProtectionAttenuationDb(JNIEnv *env, jobject) {
    (void)env;
    return gProtectionAttenuationDb.load(std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL Java_com_livemic_audio_NativeAudioBridge_startEngine(JNIEnv *env, jobject) {
    (void)env;
    engine.start();
}
extern "C" JNIEXPORT void JNICALL Java_com_livemic_audio_NativeAudioBridge_stopEngine(JNIEnv *env, jobject) {
    (void)env;
    engine.stop();
}
extern "C" JNIEXPORT jfloat JNICALL Java_com_livemic_audio_NativeAudioBridge_getCurrentLevelDb(JNIEnv *env, jobject) {
    (void)env;
    return gLevelDb.load(std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_livemic_audio_NativeAudioBridge_setProtectionTuning(
        JNIEnv *env, jobject, jfloat gateSensitivity, jfloat guardStrength, jfloat recoverySpeed) {
    (void)env;
    gGateSensitivity.store(std::clamp(static_cast<float>(gateSensitivity), 0.0f, 1.0f), std::memory_order_relaxed);
    gGuardStrength.store(std::clamp(static_cast<float>(guardStrength), 0.0f, 1.0f), std::memory_order_relaxed);
    gRecoverySpeed.store(std::clamp(static_cast<float>(recoverySpeed), 0.0f, 1.0f), std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_livemic_audio_NativeAudioBridge_setHissReduction(
        JNIEnv *env, jobject, jfloat amount) {
    (void)env;
    gHissReduction.store(std::clamp(static_cast<float>(amount), 0.0f, 1.0f), std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_livemic_audio_NativeAudioBridge_setEqualizerBands(
        JNIEnv *env, jobject, jfloat lowGain, jfloat midGain, jfloat highGain) {
    (void)env;
    gEqLowGain.store(std::clamp(static_cast<float>(lowGain), 0.4f, 1.6f), std::memory_order_relaxed);
    gEqMidGain.store(std::clamp(static_cast<float>(midGain), 0.4f, 1.6f), std::memory_order_relaxed);
    gEqHighGain.store(std::clamp(static_cast<float>(highGain), 0.4f, 1.6f), std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_com_livemic_audio_NativeAudioBridge_setOutputGain(
        JNIEnv *env, jobject, jfloat gain) {
    (void)env;
    gOutputGain.store(std::clamp(static_cast<float>(gain), 0.0f, 1.5f), std::memory_order_relaxed);
}
extern "C" JNIEXPORT jfloat JNICALL Java_com_livemic_audio_NativeAudioBridge_getProtectionAttenuationDb(JNIEnv *env, jobject) {
    (void)env;
    return gProtectionAttenuationDb.load(std::memory_order_relaxed);
}