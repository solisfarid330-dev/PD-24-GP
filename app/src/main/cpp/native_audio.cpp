#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <memory>
#include <mutex>
#include <vector>

namespace {
constexpr const char* kTag = "PD24Audio";
constexpr int kPadCount = 16;
constexpr int kPatternCount = 16;
constexpr int kStepCount = 16;

using StepMatrix = std::array<std::array<std::array<std::atomic<bool>, kStepCount>, kPadCount>, kPatternCount>;
StepMatrix gSteps{};
std::atomic<int> gTempoBpm{120};
std::atomic<int> gActivePattern{0};
std::atomic<int> gCurrentStep{0};
std::atomic<bool> gSequencerPlaying{false};
std::atomic<bool> gRestartSequencer{true};

struct Sample {
    std::vector<float> data;
    int32_t sampleRate = 48000;
};

class SamplerCallback final : public oboe::AudioStreamDataCallback {
public:
    void loadSamples(const std::array<Sample, kPadCount>& samples, int32_t outputRate) {
        samples_ = samples;
        outputRate_ = outputRate;
        for (int pad = 0; pad < kPadCount; ++pad) {
            positions_[static_cast<size_t>(pad)] = static_cast<double>(samples_[static_cast<size_t>(pad)].data.size());
            pending_[static_cast<size_t>(pad)].store(false);
        }
    }

    void triggerPad(int pad) {
        if (pad >= 0 && pad < kPadCount) pending_[static_cast<size_t>(pad)].store(true);
    }
    void setStep(int pattern, int track, int step, bool enabled) {
        if (pattern >= 0 && pattern < kPatternCount && track >= 0 && track < kPadCount && step >= 0 && step < kStepCount)
            gSteps[static_cast<size_t>(pattern)][static_cast<size_t>(track)][static_cast<size_t>(step)].store(enabled);
    }
    void setTempo(int bpm) { gTempoBpm.store(std::max(40, std::min(240, bpm))); }
    void setPattern(int pattern) { if (pattern >= 0 && pattern < kPatternCount) gActivePattern.store(pattern); }
    void setSequencerPlaying(bool playing) { gRestartSequencer.store(true); gSequencerPlaying.store(playing); }

    oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream*, void* audioData, int32_t numFrames) override {
        auto* output = static_cast<float*>(audioData);
        std::fill(output, output + numFrames * 2, 0.0f);

        for (int pad = 0; pad < kPadCount; ++pad) {
            if (pending_[static_cast<size_t>(pad)].exchange(false)) {
                positions_[static_cast<size_t>(pad)] = 0.0;
            }
        }

        if (gRestartSequencer.exchange(false)) { currentStep_ = 0; framesUntilNextStep_ = 0.0; }
        const bool sequencerActive = gSequencerPlaying.load();
        const int activePattern = gActivePattern.load();
        const double framesPerStep = static_cast<double>(outputRate_) * 60.0 / (static_cast<double>(gTempoBpm.load()) * 4.0);
        for (int32_t frame = 0; frame < numFrames; ++frame) {
            if (sequencerActive && framesUntilNextStep_ <= 0.0) {
                gCurrentStep.store(currentStep_);
                for (int pad = 0; pad < kPadCount; ++pad) {
                    if (gSteps[static_cast<size_t>(activePattern)][static_cast<size_t>(pad)][static_cast<size_t>(currentStep_)].load()) {
                        positions_[static_cast<size_t>(pad)] = 0.0;
                        pending_[static_cast<size_t>(pad)].store(false);
                    }
                }
                currentStep_ = (currentStep_ + 1) % kStepCount;
                framesUntilNextStep_ += framesPerStep;
            }
            if (sequencerActive) framesUntilNextStep_ -= 1.0;
            float mixed = 0.0f;
            for (int pad = 0; pad < kPadCount; ++pad) {
                const auto& sample = samples_[static_cast<size_t>(pad)];
                double& position = positions_[static_cast<size_t>(pad)];
                const size_t length = sample.data.size();
                if (length > 0 && position < static_cast<double>(length)) {
                    const size_t index = static_cast<size_t>(position);
                    const size_t next = std::min(index + 1, length - 1);
                    const float fraction = static_cast<float>(position - static_cast<double>(index));
                    mixed += sample.data[index] +
                            (sample.data[next] - sample.data[index]) * fraction;
                    position += static_cast<double>(sample.sampleRate) /
                                static_cast<double>(outputRate_);
                }
            }
            mixed = std::max(-1.0f, std::min(1.0f, mixed));
            output[frame * 2] = mixed;
            output[frame * 2 + 1] = mixed;
        }
        return oboe::DataCallbackResult::Continue;
    }

private:
    std::array<Sample, kPadCount> samples_{};
    std::array<std::atomic<bool>, kPadCount> pending_{};
    std::array<double, kPadCount> positions_{};
    int32_t outputRate_ = 48000;
    int currentStep_ = 0;
    double framesUntilNextStep_ = 0.0;
};

std::array<Sample, kPadCount> gSamples{};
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

    gCallback->loadSamples(gSamples, gStream->getSampleRate());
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

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeLoadSample(
        JNIEnv* env, jclass, jint pad, jfloatArray samples, jint sampleRate) {
    if (pad < 0 || pad >= kPadCount || samples == nullptr || sampleRate <= 0) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (streamIsRunning()) return JNI_FALSE;

    const jsize length = env->GetArrayLength(samples);
    if (length <= 0) return JNI_FALSE;
    std::vector<float> decoded(static_cast<size_t>(length));
    env->GetFloatArrayRegion(samples, 0, length, decoded.data());
    if (env->ExceptionCheck()) return JNI_FALSE;

    gSamples[static_cast<size_t>(pad)].data = std::move(decoded);
    gSamples[static_cast<size_t>(pad)].sampleRate = sampleRate;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeClearSample(JNIEnv*, jclass, jint pad) {
    if (pad < 0 || pad >= kPadCount) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (streamIsRunning()) return JNI_FALSE;
    gSamples[static_cast<size_t>(pad)].data.clear();
    gSamples[static_cast<size_t>(pad)].sampleRate = 48000;
    return JNI_TRUE;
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

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetStep(JNIEnv*, jclass, jint pattern, jint track, jint step, jboolean enabled) {
    if (gCallback) gCallback->setStep(pattern, track, step, enabled == JNI_TRUE);
}
extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetTempo(JNIEnv*, jclass, jint bpm) {
    if (gCallback) gCallback->setTempo(bpm);
}
extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetSequencerPlaying(JNIEnv*, jclass, jboolean playing) {
    if (gCallback) gCallback->setSequencerPlaying(playing == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetPattern(JNIEnv*, jclass, jint pattern) {
    if (gCallback) gCallback->setPattern(pattern);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeGetCurrentStep(JNIEnv*, jclass) {
    return gCurrentStep.load();
}
