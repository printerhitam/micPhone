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

class LiveMicEngine : public AudioStreamDataCallback {
public:
    ManagedStream mRecordingStream;
    ManagedStream mPlaybackStream;
    bool mRunning = false;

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
        const int32_t channelCount = static_cast<int32_t>(mPlaybackStream->getChannelCount());
        const float *floatDataRead = static_cast<const float *>(audioData);
        const int32_t sampleCount = framesRead * channelCount;
        for (int32_t i = 0; i < sampleCount; ++i) {
            const float sample = floatDataRead[i];
            rmsAccum += sample * sample;
        }
        const float rms = sampleCount > 0 ? std::sqrt(rmsAccum / static_cast<float>(sampleCount)) : 0.0f;
        const float db = 20.0f * std::log10(rms + 1e-7f);
        gLevelDb.store(std::max(-90.0f, std::min(0.0f, db)), std::memory_order_relaxed);

        if (framesRead < numFrames) {
            float *floatData = static_cast<float *>(audioData);
            std::memset(floatData + (framesRead * channelCount), 0,
                        static_cast<size_t>(numFrames - framesRead) * static_cast<size_t>(channelCount) * sizeof(float));
        }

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
        gLevelDb.store(-90.0f, std::memory_order_relaxed);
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