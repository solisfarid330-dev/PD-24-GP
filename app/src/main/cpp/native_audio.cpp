#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>

#include <array>
#include <atomic>
#include <cmath>
#include <memory>
#include <mutex>
#include <vector>
#include <algorithm>

namespace {
constexpr const char* kTag = "PD24Audio";
constexpr int kPadCount = 16;

class SamplerCallback final : public oboe::AudioStreamDataCallback {
public:
    void loadTestSample(int32_t sampleRate) {
        const int32_t length = sampleRate / 3;
        sample_.resize(static_cast<size_t>(length));
        for (int32_t i = 0; i < length; ++i) {
            const float t = static_cast<float>(i) / static_cast<float>(sampleRate);
            const float envelope = std::exp(-t * 13.0f);
            const float body = std::sin(2.0f * 3.14159265f * 110.0f * t);
            const float snap = std::sin(2.0f * 3.14159265f * 660.0f * t) * std::exp(-t * 45.0f);
            sample_[static_cast<size_t>(i)] = (body * 0.65f + snap * 0.35f) * envelope * 0.8f;
        }
        // A newly loaded sample is not playing. Each voice starts at the
        // end of the sample and becomes active only after an explicit pad tap.
        positions_.fill(sample_.size());
    }

    void triggerPad(int pad) {
        if (pad >= 0 && pad < kPadCount) pending_[static_cast<size_t>(pad)].store(true);
    }

    oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream*, void* audioData, int32_t numFrames) override {
        auto* output = static_cast<float*>(audioData);
        std::fill(output, output + numFrames * 2, 0.0f);

        for (int pad = 0; pad < kPadCount; ++pad) {
            if (pending_[static_cast<size_t>(pad)].exchange(false)) {
                positions_[static_cast<size_t>(pad)] = 0;
            }
        }

        const size_t sampleLength = sample_.size();
        for (int32_t frame = 0; frame < numFrames; ++frame) {
            float mixed = 0.0f;
            for (int pad = 0; pad < kPadCount; ++pad) {
                size_t& position = positions_[static_cast<size_t>(pad)];
                if (position < sampleLength) {
                    mixed += sample_[position++];
                }
            }
            mixed = std::max(-1.0f, std::min(1.0f, mixed));
            output[frame * 2] = mixed;
            output[frame * 2 + 1] = mixed;
        }
        return oboe::DataCallbackResult::Continue;
    }

private:
    std::vector<float> sample_;
    std::array<std::atomic<bool>, kPadCount> pending_{};
    std::array<size_t, kPadCount> positions_{};
};

std::shared_ptr<oboe::AudioStream> gStream;
std::shared_ptr<SamplerCallback> gCallback;
std::mutex gStreamMutex;

bool streamIsRunning() {
    return gStream && gStream->getState() == oboe::StreamState::Started;
}

void closeStream() {
    if (gStream) {
        if (gStream->getState() == oboe::StreamState::Started) gStream->requestStop();
        gStream->close();
        gStream.reset();
    }
    gCallback.reset();
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeStart(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (streamIsRunning()) return JNI_TRUE;

    closeStream();
    gCallback = std::make_shared<SamplerCallback>();

    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setDataCallback(gCallback.get());

    const oboe::Result openResult = builder.openStream(gStream);
    if (openResult != oboe::Result::OK || !gStream) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "openStream failed: %s", oboe::convertToText(openResult));
        closeStream();
        return JNI_FALSE;
    }

    gCallback->loadTestSample(gStream->getSampleRate());
    const oboe::Result startResult = gStream->requestStart();
    if (startResult != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "requestStart failed: %s", oboe::convertToText(startResult));
        closeStream();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeStop(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    closeStream();
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeTriggerPad(JNIEnv*, jclass, jint pad) {
    if (gCallback && streamIsRunning()) gCallback->triggerPad(pad);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeIsRunning(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return streamIsRunning() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeSampleRate(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return streamIsRunning() ? gStream->getSampleRate() : 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeFramesPerBurst(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return streamIsRunning() ? gStream->getFramesPerBurst() : 0;
}
