#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>

#include <memory>
#include <mutex>

namespace {
constexpr const char* kTag = "PD24Audio";

class SilentAudioCallback final : public oboe::AudioStreamDataCallback {
public:
    oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream*,
            void* audioData,
            int32_t numFrames) override {
        auto* output = static_cast<float*>(audioData);
        const int32_t sampleCount = numFrames * 2;
        for (int32_t i = 0; i < sampleCount; ++i) {
            output[i] = 0.0f;
        }
        return oboe::DataCallbackResult::Continue;
    }
};

std::shared_ptr<oboe::AudioStream> gStream;
std::shared_ptr<SilentAudioCallback> gCallback;
std::mutex gStreamMutex;

bool streamIsRunning() {
    return gStream && gStream->getState() == oboe::StreamState::Started;
}

void closeStream() {
    if (gStream) {
        if (gStream->getState() == oboe::StreamState::Started) {
            gStream->requestStop();
        }
        gStream->close();
        gStream.reset();
    }
    gCallback.reset();
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeStart(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);

    if (streamIsRunning()) {
        return JNI_TRUE;
    }

    closeStream();
    gCallback = std::make_shared<SilentAudioCallback>();

    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setDataCallback(gCallback.get());

    const oboe::Result openResult = builder.openStream(gStream);
    if (openResult != oboe::Result::OK || !gStream) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "openStream failed: %s",
                            oboe::convertToText(openResult));
        closeStream();
        return JNI_FALSE;
    }

    const oboe::Result startResult = gStream->requestStart();
    if (startResult != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "requestStart failed: %s",
                            oboe::convertToText(startResult));
        closeStream();
        return JNI_FALSE;
    }

    __android_log_print(ANDROID_LOG_INFO, kTag, "Audio stream start requested");
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeStop(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    closeStream();
    __android_log_print(ANDROID_LOG_INFO, kTag, "Audio stream stopped and closed");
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
